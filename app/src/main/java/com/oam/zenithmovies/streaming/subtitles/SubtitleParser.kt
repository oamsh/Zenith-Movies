package com.oam.zenithmovies.streaming.subtitles

import android.util.Log
import java.io.File
import java.util.regex.Pattern

data class SubtitleCue(
    val startTimeMs: Long,
    val endTimeMs: Long,
    val text: String
)

data class ParsedSubtitleTrack(
    val id: String,
    val label: String,
    val language: String,
    val cues: List<SubtitleCue>
)

object SubtitleParser {

    private const val TAG = "SubtitleParser"
    private val HTML_TAG_REGEX = Pattern.compile("<[^>]*>")
    private val WEBVTT_HEADER_REGEX = Pattern.compile("^WEBVTT.*")
    private val TIMESTAMP_REGEX = Pattern.compile(
        """(?:(\d{1,2}):)?(\d{2}):(\d{2})[,.](\d{3})\s*-->\s*(?:(\d{1,2}):)?(\d{2}):(\d{2})[,.](\d{3})"""
    )

    /**
     * Parses a local file (.srt or .vtt) into a list of [SubtitleCue].
     */
    fun parse(file: File): List<SubtitleCue> {
        if (!file.exists() || file.length() == 0L) return emptyList()
        return try {
            val content = file.readText(Charsets.UTF_8)
            parse(content)
        } catch (e: Exception) {
            Log.e(TAG, "Error parsing subtitle file ${file.name}: ${e.message}", e)
            emptyList()
        }
    }

    /**
     * Parses raw subtitle content string (.srt or .vtt).
     */
    fun parse(content: String): List<SubtitleCue> {
        val normalized = content
            .removePrefix("\uFEFF")
            .replace("\uFEFF", "")
            .replace("\r\n", "\n")
            .replace("\r", "\n")
        val lines = normalized.split("\n")
        val cues = mutableListOf<SubtitleCue>()

        var currentStart = -1L
        var currentEnd = -1L
        val currentText = StringBuilder()

        fun flushCue() {
            if (currentStart >= 0L && currentEnd > currentStart && currentText.isNotEmpty()) {
                val clean = cleanText(currentText.toString().trim())
                if (clean.isNotBlank()) {
                    cues.add(SubtitleCue(currentStart, currentEnd, clean))
                }
            }
            currentStart = -1L
            currentEnd = -1L
            currentText.clear()
        }

        for (rawLine in lines) {
            val line = rawLine.trim()

            if (line.isEmpty()) {
                flushCue()
                continue
            }

            // Skip WebVTT header lines and metadata
            if (WEBVTT_HEADER_REGEX.matcher(line).matches() ||
                line.startsWith("NOTE") ||
                line.startsWith("STYLE") ||
                line.startsWith("REGION") ||
                line.startsWith("X-TIMESTAMP-MAP", ignoreCase = true) ||
                line.startsWith("Kind:", ignoreCase = true) ||
                line.startsWith("Language:", ignoreCase = true)
            ) {
                continue
            }

            // Check if line is a timestamp line (e.g. 00:01:23.456 --> 00:01:26.789)
            val matcher = TIMESTAMP_REGEX.matcher(line)
            if (matcher.find()) {
                flushCue() // flush previous cue if no empty line separator was present

                val startH = matcher.group(1)?.toLongOrNull() ?: 0L
                val startM = matcher.group(2)?.toLongOrNull() ?: 0L
                val startS = matcher.group(3)?.toLongOrNull() ?: 0L
                val startMs = matcher.group(4)?.toLongOrNull() ?: 0L
                currentStart = (startH * 3600 + startM * 60 + startS) * 1000 + startMs

                val endH = matcher.group(5)?.toLongOrNull() ?: 0L
                val endM = matcher.group(6)?.toLongOrNull() ?: 0L
                val endS = matcher.group(7)?.toLongOrNull() ?: 0L
                val endMs = matcher.group(8)?.toLongOrNull() ?: 0L
                currentEnd = (endH * 3600 + endM * 60 + endS) * 1000 + endMs
                continue
            }

            // Skip pure index numbers (1, 2, 3...) when outside a cue
            if (currentStart == -1L && line.all { it.isDigit() }) {
                continue
            }

            // Dialogue text
            if (currentStart >= 0L) {
                if (currentText.isNotEmpty()) currentText.append("\n")
                currentText.append(line)
            }
        }

        flushCue()
        return cues.sortedBy { it.startTimeMs }
    }

    /**
     * Binary search to find the active cue at [positionMs] in O(log N) time.
     */
    fun findActiveCue(cues: List<SubtitleCue>, positionMs: Long): SubtitleCue? {
        if (cues.isEmpty()) return null

        var low = 0
        var high = cues.size - 1

        while (low <= high) {
            val mid = (low + high) ushr 1
            val cue = cues[mid]

            when {
                positionMs < cue.startTimeMs -> high = mid - 1
                positionMs > cue.endTimeMs -> low = mid + 1
                else -> return cue
            }
        }

        // Check if previous or adjacent cue overlaps (in case of slightly loose boundaries)
        if (high in cues.indices) {
            val candidate = cues[high]
            if (positionMs in candidate.startTimeMs..candidate.endTimeMs) return candidate
        }
        if (low in cues.indices) {
            val candidate = cues[low]
            if (positionMs in candidate.startTimeMs..candidate.endTimeMs) return candidate
        }

        return null
    }

    /**
     * Cleans HTML markup, WebVTT tags, and formatting artifacts.
     */
    private fun cleanText(text: String): String {
        val withoutTags = HTML_TAG_REGEX.matcher(text).replaceAll("")
        return withoutTags
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&nbsp;", " ")
            .trim()
    }
}
