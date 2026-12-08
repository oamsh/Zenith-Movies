package com.oam.zenithmovies.streaming.download

import android.net.Uri
import android.util.Log
import java.net.URI

/**
 * Parser for HLS (HTTP Live Streaming) manifests.
 * Supports both Master Playlists (variant streams with bandwidth & resolution)
 * and Media Playlists (initialization segments #EXT-X-MAP and media segments #EXTINF).
 */
object HlsPlaylistParser {

    private const val TAG = "HlsPlaylistParser"

    data class AudioTrack(
        val uri: String,
        val groupId: String,
        val name: String,
        val language: String,
        val isDefault: Boolean
    )

    data class MasterPlaylistData(
        val variants: List<VariantStream>,
        val audioTracks: List<AudioTrack>
    )

    data class VariantStream(
        val uri: String,
        val bandwidth: Long,
        val resolution: String?,
        val width: Int,
        val height: Int,
        val audioGroupId: String? = null
    )

    data class MediaPlaylist(
        val initSegmentUri: String?,
        val segments: List<Segment>,
        val targetDurationSec: Double,
        val isFragmentedMp4: Boolean
    )

    data class Segment(
        val uri: String,
        val durationSec: Double
    )

    /**
     * Checks if the playlist content is a Master Playlist (contains variant stream declarations).
     */
    fun isMasterPlaylist(content: String): Boolean {
        return content.contains("#EXT-X-STREAM-INF")
    }

    /**
     * Parses a Master Playlist content string and extracts all variant streams and audio tracks.
     */
    fun parseMasterPlaylistData(content: String, baseUrl: String): MasterPlaylistData {
        val variants = mutableListOf<VariantStream>()
        val audioTracks = mutableListOf<AudioTrack>()
        val lines = content.lines().map { it.trim() }

        var currentBandwidth: Long = 0
        var currentResolution: String? = null
        var currentWidth = 0
        var currentHeight = 0
        var currentAudioGroup: String? = null

        for (i in lines.indices) {
            val line = lines[i]
            if (line.startsWith("#EXT-X-MEDIA:") && line.contains("TYPE=AUDIO")) {
                val groupMatch = Regex("""GROUP-ID="([^"]+)"""").find(line)
                val nameMatch = Regex("""NAME="([^"]+)"""").find(line)
                val langMatch = Regex("""LANGUAGE="([^"]+)"""").find(line)
                val uriMatch = Regex("""URI="([^"]+)"""").find(line)
                val isDefault = line.contains("DEFAULT=YES") || line.contains("AUTOSELECT=YES")

                val group = groupMatch?.groupValues?.get(1).orEmpty()
                val name = nameMatch?.groupValues?.get(1) ?: group
                val lang = langMatch?.groupValues?.get(1).orEmpty()
                val rawUri = uriMatch?.groupValues?.get(1)

                if (!rawUri.isNullOrBlank()) {
                    val resolvedAudioUri = resolveUrl(baseUrl, rawUri)
                    audioTracks.add(
                        AudioTrack(
                            uri = resolvedAudioUri,
                            groupId = group,
                            name = name,
                            language = lang,
                            isDefault = isDefault
                        )
                    )
                }
            } else if (line.startsWith("#EXT-X-STREAM-INF:")) {
                // Parse BANDWIDTH
                val bwMatch = Regex("""BANDWIDTH=(\d+)""").find(line)
                currentBandwidth = bwMatch?.groupValues?.get(1)?.toLongOrNull() ?: 0L

                // Parse RESOLUTION
                val resMatch = Regex("""RESOLUTION=(\d+)x(\d+)""").find(line)
                if (resMatch != null) {
                    currentWidth = resMatch.groupValues[1].toIntOrNull() ?: 0
                    currentHeight = resMatch.groupValues[2].toIntOrNull() ?: 0
                    currentResolution = "${currentWidth}x${currentHeight}"
                } else {
                    currentWidth = 0
                    currentHeight = 0
                    currentResolution = null
                }

                // Parse AUDIO Group
                val audioMatch = Regex("""AUDIO="([^"]+)"""").find(line)
                currentAudioGroup = audioMatch?.groupValues?.get(1)
            } else if (line.isNotEmpty() && !line.startsWith("#")) {
                val resolvedUri = resolveUrl(baseUrl, line)
                variants.add(
                    VariantStream(
                        uri = resolvedUri,
                        bandwidth = currentBandwidth,
                        resolution = currentResolution,
                        width = currentWidth,
                        height = currentHeight,
                        audioGroupId = currentAudioGroup
                    )
                )
                currentBandwidth = 0
                currentResolution = null
                currentWidth = 0
                currentHeight = 0
                currentAudioGroup = null
            }
        }
        return MasterPlaylistData(variants, audioTracks)
    }

    /**
     * Backward-compatible helper returning list of variant streams.
     */
    fun parseMasterPlaylist(content: String, baseUrl: String): List<VariantStream> {
        return parseMasterPlaylistData(content, baseUrl).variants
    }

    /**
     * Selects the best variant stream matching the target quality label (e.g. "1080p", "720p", "480p").
     */
    fun selectBestVariant(variants: List<VariantStream>, targetQualityLabel: String): VariantStream? {
        if (variants.isEmpty()) return null

        val targetHeight = when {
            "1080" in targetQualityLabel -> 1080
            "720" in targetQualityLabel -> 720
            "480" in targetQualityLabel -> 480
            "360" in targetQualityLabel -> 360
            "240" in targetQualityLabel || "266" in targetQualityLabel -> 240
            else -> null
        }

        if (targetHeight != null) {
            val exactMatch = variants.find { it.height == targetHeight }
            if (exactMatch != null) return exactMatch

            val sortedByHeightDiff = variants.filter { it.height > 0 }
                .minByOrNull { kotlin.math.abs(it.height - targetHeight) }
            if (sortedByHeightDiff != null) return sortedByHeightDiff
        }

        // Fallback: pick the highest bandwidth variant
        return variants.maxByOrNull { it.bandwidth } ?: variants.first()
    }

    /**
     * Parses a Media Playlist content string into segments and optional init segment.
     */
    fun parseMediaPlaylist(content: String, baseUrl: String): MediaPlaylist {
        val lines = content.lines().map { it.trim() }
        var initSegmentUri: String? = null
        val segments = mutableListOf<Segment>()
        var targetDuration = 6.0
        var currentDuration = 6.0
        var isFmp4 = false

        for (line in lines) {
            when {
                line.startsWith("#EXT-X-TARGETDURATION:") -> {
                    targetDuration = line.substringAfter(":").toDoubleOrNull() ?: 6.0
                }
                line.startsWith("#EXT-X-MAP:") -> {
                    isFmp4 = true
                    val uriMatch = Regex("""URI="([^"]+)"""").find(line)
                    if (uriMatch != null) {
                        initSegmentUri = resolveUrl(baseUrl, uriMatch.groupValues[1])
                    }
                }
                line.startsWith("#EXTINF:") -> {
                    val durationStr = line.substringAfter(":").substringBefore(",")
                    currentDuration = durationStr.toDoubleOrNull() ?: targetDuration
                }
                line.isNotEmpty() && !line.startsWith("#") -> {
                    val resolvedUri = resolveUrl(baseUrl, line)
                    if (resolvedUri.contains(".m4s") || resolvedUri.contains("init-")) {
                        isFmp4 = true
                    }
                    segments.add(Segment(resolvedUri, currentDuration))
                }
            }
        }

        return MediaPlaylist(
            initSegmentUri = initSegmentUri,
            segments = segments,
            targetDurationSec = targetDuration,
            isFragmentedMp4 = isFmp4
        )
    }

    /**
     * Resolves a relative or absolute URL against baseUrl.
     * Preserves authentication tokens / query parameters from baseUrl if the relative URL lacks query params.
     */
    fun resolveUrl(baseUrl: String, relativeOrAbsoluteUri: String): String {
        return try {
            if (relativeOrAbsoluteUri.startsWith("http://") || relativeOrAbsoluteUri.startsWith("https://")) {
                relativeOrAbsoluteUri
            } else {
                val base = URI(baseUrl)
                val resolved = base.resolve(relativeOrAbsoluteUri)
                var resolvedStr = resolved.toString()

                // If relative path did not contain query params, but base did, propagate query params
                if (!relativeOrAbsoluteUri.contains("?") && !base.query.isNullOrBlank() && !resolvedStr.contains("?")) {
                    resolvedStr += "?${base.query}"
                }
                resolvedStr
            }
        } catch (e: Exception) {
            Log.w(TAG, "URI resolve fallback for $relativeOrAbsoluteUri with base $baseUrl: ${e.message}")
            if (relativeOrAbsoluteUri.startsWith("http://") || relativeOrAbsoluteUri.startsWith("https://")) {
                relativeOrAbsoluteUri
            } else {
                val cleanBase = baseUrl.substringBeforeLast("/")
                "$cleanBase/$relativeOrAbsoluteUri"
            }
        }
    }
}
