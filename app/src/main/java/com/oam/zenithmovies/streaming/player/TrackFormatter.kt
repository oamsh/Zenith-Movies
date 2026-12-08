package com.oam.zenithmovies.streaming.player

import androidx.media3.common.Format
import java.util.Locale

/**
 * Builds user-friendly labels and descriptions for media tracks (Video, Audio, Subtitles).
 *
 * Converts raw metadata, ISO language codes, bitrate metrics, and audio channel configurations
 * into clean, readable text suitable for TV and mobile display.
 */
object TrackFormatter {

    /**
     * Produces a clean audio track title, prioritizing human-readable language names.
     * e.g., "English", "Hindi", "Spanish", or "English (Director's Commentary)".
     */
    fun audioTitle(format: Format, fallbackIndex: Int): String {
        val rawLabel = format.label?.trim()
        val label = if (rawLabel != null && rawLabel.any { it.isLetterOrDigit() }) rawLabel else null
        val rawLang = format.language?.trim()
        val lang = if (rawLang != null && rawLang.any { it.isLetter() }) rawLang else null

        val displayLang = if (!lang.isNullOrBlank() && !lang.equals("und", ignoreCase = true)) {
            val loc = Locale(lang)
            val d = loc.displayLanguage
            if (!d.isNullOrBlank() && !d.equals(lang, ignoreCase = true)) d else lang.uppercase(Locale.US)
        } else {
            null
        }

        return when {
            !label.isNullOrBlank() && !displayLang.isNullOrBlank() && !label.equals(displayLang, ignoreCase = true) ->
                "$displayLang ($label)"
            !displayLang.isNullOrBlank() -> displayLang
            !label.isNullOrBlank() -> label
            fallbackIndex == 0 -> "English (Default)"
            else -> "Audio Track ${fallbackIndex + 1}"
        }
    }

    /**
     * Produces audio channel and bitrate details.
     * e.g., "Stereo · 128 kbps" or "5.1 Surround · 384 kbps".
     */
    fun audioDescription(format: Format): String {
        val parts = mutableListOf<String>()
        val channels = when (format.channelCount) {
            1 -> "Mono"
            2 -> "Stereo"
            6 -> "5.1 Surround"
            8 -> "7.1 Surround"
            in 3..Int.MAX_VALUE -> "${format.channelCount} Channels"
            else -> null
        }
        if (channels != null) parts.add(channels)

        val bitrate = formatBitrate(if (format.bitrate > 0) format.bitrate else format.peakBitrate)
        if (bitrate.isNotBlank()) parts.add(bitrate)

        val sampleRate = sampleRateOf(format)
        if (sampleRate != null) parts.add(sampleRate)

        return parts.joinToString(" · ")
    }

    /**
     * Produces a clean video quality title.
     * e.g., "1080p (FHD)", "720p (HD)", "480p (SD)", "360p".
     */
    fun videoTitle(format: Format): String {
        val height = format.height
        val width = format.width
        return when {
            height >= 2160 -> "4K (2160p)"
            height >= 1440 -> "2K (1440p)"
            height >= 1080 -> "1080p (FHD)"
            height >= 720 -> "720p (HD)"
            height >= 480 -> "480p (SD)"
            height >= 360 -> "360p"
            height > 0 -> "${height}p"
            width > 0 -> "${width}w"
            else -> "Standard Definition"
        }
    }

    /**
     * Produces resolution and bitrate metadata for video renditions.
     * e.g., "1920x1080 · 3.8 Mbps · 24 fps".
     */
    fun videoDescription(format: Format): String {
        val parts = mutableListOf<String>()
        val w = format.width
        val h = format.height
        if (w > 0 && h > 0) {
            parts.add("${w}x${h}")
        }
        val bitrate = formatBitrate(if (format.bitrate > 0) format.bitrate else format.peakBitrate)
        if (bitrate.isNotBlank()) parts.add(bitrate)

        val fps = format.frameRate
        if (fps > 0) parts.add(String.format(Locale.US, "%.0f fps", fps))

        return parts.joinToString(" · ")
    }

    /**
     * Produces a clean subtitle track title.
     * e.g., "English", "English (HI)", "Spanish", "Hindi".
     */
    fun subtitleTitle(format: Format, fallbackIndex: Int): String {
        val label = format.label?.trim()
        val lang = format.language?.trim()

        val displayLang = if (!lang.isNullOrBlank() && !lang.equals("und", ignoreCase = true)) {
            val loc = Locale(lang)
            val d = loc.displayLanguage
            if (!d.isNullOrBlank() && !d.equals(lang, ignoreCase = true)) d else lang.uppercase(Locale.US)
        } else {
            null
        }

        return when {
            !label.isNullOrBlank() && !displayLang.isNullOrBlank() && !label.equals(displayLang, ignoreCase = true) ->
                "$displayLang ($label)"
            !displayLang.isNullOrBlank() -> displayLang
            !label.isNullOrBlank() -> label
            else -> "Subtitle ${fallbackIndex + 1}"
        }
    }

    /**
     * Formats integer bitrate into Mbps / kbps string.
     */
    fun formatBitrate(bitrate: Int): String {
        if (bitrate <= 0) return ""
        return when {
            bitrate >= 1_000_000 -> String.format(Locale.US, "%.1f Mbps", bitrate / 1_000_000.0)
            bitrate >= 1_000 -> String.format(Locale.US, "%d kbps", bitrate / 1_000)
            else -> String.format(Locale.US, "%d bps", bitrate)
        }
    }

    private val LANGUAGE_MAP = mapOf(
        "hin" to "Hindi", "hi" to "Hindi",
        "eng" to "English", "en" to "English",
        "twi" to "Twi", "tw" to "Twi",
        "jpn" to "Japanese", "ja" to "Japanese",
        "spa" to "Spanish", "es" to "Spanish",
        "fre" to "French", "fra" to "French", "fr" to "French",
        "ger" to "German", "deu" to "German", "de" to "German",
        "ita" to "Italian", "it" to "Italian",
        "kor" to "Korean", "ko" to "Korean",
        "chi" to "Chinese", "zho" to "Chinese", "zh" to "Chinese",
        "rus" to "Russian", "ru" to "Russian",
        "por" to "Portuguese", "pt" to "Portuguese",
        "tam" to "Tamil", "ta" to "Tamil",
        "tel" to "Telugu", "te" to "Telugu",
        "mal" to "Malayalam", "ml" to "Malayalam",
        "kan" to "Kannada", "kn" to "Kannada",
        "ben" to "Bengali", "bn" to "Bengali",
        "pan" to "Punjabi", "pa" to "Punjabi",
        "mar" to "Marathi", "mr" to "Marathi",
        "guj" to "Gujarati", "gu" to "Gujarati",
        "urd" to "Urdu", "ur" to "Urdu",
        "ara" to "Arabic", "ar" to "Arabic",
        "ind" to "Indonesian", "id" to "Indonesian",
        "tha" to "Thai", "th" to "Thai",
        "vie" to "Vietnamese", "vi" to "Vietnamese",
        "tur" to "Turkish", "tr" to "Turkish",
        "sin" to "Sinhala", "si" to "Sinhala",
        "nep" to "Nepali", "ne" to "Nepali",
        "nld" to "Dutch", "dut" to "Dutch", "nl" to "Dutch",
        "swe" to "Swedish", "sv" to "Swedish",
        "nor" to "Norwegian", "no" to "Norwegian",
        "dan" to "Danish", "da" to "Danish",
        "fin" to "Finnish", "fi" to "Finnish",
        "pol" to "Polish", "pl" to "Polish",
        "ces" to "Czech", "cze" to "Czech", "cs" to "Czech",
        "ell" to "Greek", "gre" to "Greek", "el" to "Greek",
        "heb" to "Hebrew", "he" to "Hebrew",
        "fas" to "Persian", "per" to "Persian", "fa" to "Persian",
        "msa" to "Malay", "may" to "Malay", "ms" to "Malay",
        "fil" to "Filipino", "tgl" to "Tagalog", "tl" to "Tagalog",
        "ukr" to "Ukrainian", "uk" to "Ukrainian",
        "ron" to "Romanian", "rum" to "Romanian", "ro" to "Romanian",
        "hun" to "Hungarian", "hu" to "Hungarian"
    )

    /**
     * Resolves human-readable language name matching Vega's languageLabel helper.
     */
    fun languageLabel(language: String?, fallback: String = "Unknown"): String {
        val value = language?.trim()
        if (value.isNullOrBlank() || value.equals("und", ignoreCase = true) || value.equals("unknown", ignoreCase = true)) {
            return fallback
        }
        val code = value.lowercase(Locale.ROOT).replace('_', '-')
        LANGUAGE_MAP[code]?.let { return it }
        val base = code.substringBefore('-')
        LANGUAGE_MAP[base]?.let { return it }

        val loc = Locale(base)
        val d = loc.displayLanguage
        if (!d.isNullOrBlank() && !d.equals(base, ignoreCase = true)) {
            return d.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
        }
        return value.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
    }

    private fun sampleRateOf(format: Format): String? {
        val rate = format.sampleRate
        if (rate <= 0) return null
        return String.format(Locale.US, "%.1f kHz", rate / 1000.0)
    }
}
