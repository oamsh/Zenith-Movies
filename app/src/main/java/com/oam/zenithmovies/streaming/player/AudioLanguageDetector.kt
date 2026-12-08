package com.oam.zenithmovies.streaming.player

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import java.util.Locale

/**
 * Robust language detection, normalization, and audio stream metadata extractor.
 * Modeled after the Vega multi-audio pipeline to support multi-track MKV, HLS alternate audio,
 * and regional provider releases (Hindi, Tamil, Telugu, English, etc.).
 */
object AudioLanguageDetector {

    data class AudioMetadata(
        val languageCode: String,
        val displayLanguage: String,
        val codecLabel: String,
        val channelLayout: String,
        val bitrateText: String,
        val fullDescription: String
    )

    private val LANGUAGE_MAP = mapOf(
        "hi" to "Hindi",
        "hin" to "Hindi",
        "hindi" to "Hindi",
        "en" to "English",
        "eng" to "English",
        "english" to "English",
        "ta" to "Tamil",
        "tam" to "Tamil",
        "tamil" to "Tamil",
        "te" to "Telugu",
        "tel" to "Telugu",
        "telugu" to "Telugu",
        "ml" to "Malayalam",
        "mal" to "Malayalam",
        "malayalam" to "Malayalam",
        "kn" to "Kannada",
        "kan" to "Kannada",
        "kannada" to "Kannada",
        "bn" to "Bengali",
        "ben" to "Bengali",
        "bengali" to "Bengali",
        "mr" to "Marathi",
        "mar" to "Marathi",
        "marathi" to "Marathi",
        "pa" to "Punjabi",
        "pan" to "Punjabi",
        "punjabi" to "Punjabi",
        "gu" to "Gujarati",
        "guj" to "Gujarati",
        "gujarati" to "Gujarati",
        "es" to "Spanish",
        "spa" to "Spanish",
        "spanish" to "Spanish",
        "fr" to "French",
        "fra" to "French",
        "french" to "French",
        "de" to "German",
        "ger" to "German",
        "deu" to "German",
        "german" to "German",
        "it" to "Italian",
        "ita" to "Italian",
        "italian" to "Italian",
        "ja" to "Japanese",
        "jpn" to "Japanese",
        "japanese" to "Japanese",
        "ko" to "Korean",
        "kor" to "Korean",
        "korean" to "Korean",
        "ru" to "Russian",
        "rus" to "Russian",
        "russian" to "Russian",
        "pt" to "Portuguese",
        "por" to "Portuguese",
        "portuguese" to "Portuguese",
        "zh" to "Chinese",
        "chi" to "Chinese",
        "zho" to "Chinese",
        "chinese" to "Chinese"
    )

    /**
     * Normalizes any ISO-639-1 / ISO-639-2 / raw string into a standard 2-letter language code.
     */
    fun normalizeLanguageCode(rawCode: String?): String {
        if (rawCode.isNullOrBlank()) return "en"
        val clean = rawCode.trim().trim('"', '\'', ' ', '[', ']', '(', ')', '{', '}').lowercase(Locale.US)
        if (clean.isBlank() || clean == "und" || clean == "null" || !clean.any { it.isLetter() }) return "en"
        return when {
            clean.startsWith("hi") -> "hi"
            clean.startsWith("en") -> "en"
            clean.startsWith("ta") -> "ta"
            clean.startsWith("te") -> "te"
            clean.startsWith("ml") -> "ml"
            clean.startsWith("kn") -> "kn"
            clean.startsWith("bn") -> "bn"
            clean.startsWith("mr") -> "mr"
            clean.startsWith("pa") -> "pa"
            clean.startsWith("gu") -> "gu"
            clean.startsWith("es") || clean.startsWith("spa") -> "es"
            clean.startsWith("fr") || clean.startsWith("fra") -> "fr"
            clean.startsWith("de") -> "de"
            clean.startsWith("it") -> "it"
            clean.startsWith("ja") -> "ja"
            clean.startsWith("ko") -> "ko"
            clean.startsWith("ru") -> "ru"
            clean.startsWith("pt") -> "pt"
            clean.startsWith("zh") -> "zh"
            clean.length >= 2 -> clean.take(2)
            else -> "en"
        }
    }

    /**
     * Resolves a human-friendly language name for any language code or format label.
     */
    fun getDisplayLanguage(codeOrLabel: String?): String {
        if (codeOrLabel.isNullOrBlank()) return "English"
        val clean = codeOrLabel.trim().trim('"', '\'', ' ', '[', ']', '(', ')', '{', '}').lowercase(Locale.US)
        if (clean.isBlank() || clean == "und" || clean == "null" || !clean.any { it.isLetter() }) return "English"
        LANGUAGE_MAP[clean]?.let { return it }

        val norm = normalizeLanguageCode(clean)
        LANGUAGE_MAP[norm]?.let { return it }

        // Fallback to java.util.Locale
        return try {
            val loc = Locale.forLanguageTag(norm)
            val d = loc.displayLanguage
            if (!d.isNullOrBlank() && !d.equals(norm, ignoreCase = true)) d else norm.uppercase(Locale.US)
        } catch (_: Exception) {
            clean.replaceFirstChar { it.uppercase() }
        }
    }

    /**
     * Scans release names, server titles, or tags to extract all supported audio language codes.
     */
    fun detectLanguagesFromText(text: String): List<String> {
        if (text.isBlank()) return listOf("en")
        val lower = text.lowercase(Locale.US)
        val detected = mutableSetOf<String>()

        val isDualAudio = lower.contains("dual audio") || lower.contains("dual-audio") || lower.contains("dual")
        val isMultiAudio = lower.contains("multi audio") || lower.contains("multi-audio") || lower.contains("multi")

        if (lower.contains("hindi") || lower.contains("hin") || isDualAudio) {
            detected.add("hi")
        }
        if (lower.contains("english") || lower.contains("eng") || isDualAudio || detected.isEmpty()) {
            detected.add("en")
        }
        if (lower.contains("tamil") || lower.contains("tam")) {
            detected.add("ta")
        }
        if (lower.contains("telugu") || lower.contains("tel")) {
            detected.add("te")
        }
        if (lower.contains("malayalam") || lower.contains("mal")) {
            detected.add("ml")
        }
        if (lower.contains("kannada") || lower.contains("kan")) {
            detected.add("kn")
        }
        if (lower.contains("bengali") || lower.contains("ben")) {
            detected.add("bn")
        }
        if (lower.contains("marathi") || lower.contains("mar")) {
            detected.add("mr")
        }
        if (lower.contains("spanish") || lower.contains("esp") || lower.contains("spa")) {
            detected.add("es")
        }
        if (lower.contains("french") || lower.contains("fra")) {
            detected.add("fr")
        }
        if (lower.contains("japanese") || lower.contains("jpn")) {
            detected.add("ja")
        }
        if (lower.contains("korean") || lower.contains("kor")) {
            detected.add("ko")
        }

        if (isMultiAudio && !detected.contains("hi")) {
            detected.add("hi")
        }

        return if (detected.isNotEmpty()) detected.toList() else listOf("en")
    }

    /**
     * Extracts languages from multiple combined text segments.
     */
    fun detectLanguages(vararg texts: String): List<String> {
        val combined = texts.filter { it.isNotBlank() }.joinToString(" ")
        return detectLanguagesFromText(combined)
    }

    /**
     * Checks if given text fragments represent a multi-audio / dual-audio release.
     */
    fun isMultiAudio(vararg texts: String): Boolean {
        val combined = texts.filter { it.isNotBlank() }.joinToString(" ").lowercase(Locale.US)
        if (combined.contains("dual") || combined.contains("multi")) return true
        val langs = detectLanguagesFromText(combined)
        return langs.size > 1
    }

    /**
     * Builds a clean user-facing audio badge for a stream release.
     * e.g., "Dual-Audio [Hindi + English]", "Multi-Audio", "Hindi", "English".
     */
    fun buildAudioBadge(languages: List<String>, rawAudioInfo: String): String {
        val raw = rawAudioInfo.trim()
        if (raw.isNotBlank()) {
            val lower = raw.lowercase(Locale.US)
            if (lower.contains("hindi") && lower.contains("english")) return "Dual-Audio (Hindi + English)"
            if (lower.contains("dual")) return "Dual-Audio (Hindi + English)"
            if (lower.contains("multi")) return "Multi-Audio"
            if (lower.contains("hindi")) return "Hindi"
            if (lower.contains("tamil")) return "Tamil"
            if (lower.contains("telugu")) return "Telugu"
            if (lower.contains("english")) return "English"
        }

        return when {
            languages.contains("hi") && languages.contains("en") -> "Dual-Audio (Hindi + English)"
            languages.size > 2 -> "Multi-Audio (${languages.take(3).joinToString(" + ") { getDisplayLanguage(it) }})"
            languages.contains("hi") -> "Hindi"
            languages.contains("ta") -> "Tamil"
            languages.contains("te") -> "Telugu"
            languages.contains("es") -> "Spanish"
            languages.contains("fr") -> "French"
            languages.contains("en") -> "English"
            else -> "English"
        }
    }

    /**
     * Extracts readable audio metadata (language, codec, channels, bitrate) from an ExoPlayer Format.
     */
    fun extractMetadata(
        format: Format,
        fallbackIndex: Int,
        sourceOrigin: String,
        isDualAudioContext: Boolean = false
    ): AudioMetadata {
        val rawLang = format.language?.trim()?.trim('"', '\'', ' ', '[', ']', '(', ')', '{', '}').orEmpty()
        val rawLabel = format.label?.trim()?.trim('"', '\'', ' ', '[', ']', '(', ')', '{', '}').orEmpty()

        val langCode = when {
            rawLang.isNotBlank() && !rawLang.equals("und", ignoreCase = true) && rawLang.any { it.isLetter() } -> normalizeLanguageCode(rawLang)
            rawLabel.contains("Hindi", true) || rawLabel.contains("Hin", true) -> "hi"
            rawLabel.contains("English", true) || rawLabel.contains("Eng", true) -> "en"
            rawLabel.contains("Tamil", true) || rawLabel.contains("Tam", true) -> "ta"
            rawLabel.contains("Telugu", true) || rawLabel.contains("Tel", true) -> "te"
            rawLabel.contains("Malayalam", true) -> "ml"
            rawLabel.contains("Kannada", true) -> "kn"
            rawLabel.contains("Spanish", true) -> "es"
            rawLabel.contains("French", true) -> "fr"
            isDualAudioContext && fallbackIndex == 0 -> "hi"
            isDualAudioContext && fallbackIndex == 1 -> "en"
            fallbackIndex == 0 -> "en"
            else -> "en"
        }

        val baseLanguageName = getDisplayLanguage(langCode)
        val hasCustomLabel = rawLabel.isNotBlank() && rawLabel.any { it.isLetter() } &&
            !rawLabel.equals(baseLanguageName, ignoreCase = true) &&
            !rawLabel.equals("und", ignoreCase = true)
        val displayLang = if (hasCustomLabel) "$baseLanguageName ($rawLabel)" else baseLanguageName

        val codecLabel = formatCodec(format.sampleMimeType)
        val channelLayout = when (format.channelCount) {
            1 -> "Mono"
            2 -> "Stereo"
            6 -> "5.1 Surround"
            8 -> "7.1 Surround"
            in 3..Int.MAX_VALUE -> "${format.channelCount} Channels"
            else -> "Stereo"
        }

        val bitrateVal = if (format.bitrate > 0) format.bitrate else format.peakBitrate
        val bitrateText = formatBitrate(bitrateVal)

        val fullDesc = buildString {
            append(codecLabel)
            append(" · ")
            append(channelLayout)
            if (bitrateText.isNotBlank()) {
                append(" · ")
                append(bitrateText)
            }
            if (sourceOrigin.isNotBlank()) {
                append(" · ")
                append(sourceOrigin)
            }
        }

        return AudioMetadata(
            languageCode = langCode,
            displayLanguage = displayLang,
            codecLabel = codecLabel,
            channelLayout = channelLayout,
            bitrateText = bitrateText,
            fullDescription = fullDesc
        )
    }

    private fun formatCodec(mimeType: String?): String {
        return when (mimeType) {
            MimeTypes.AUDIO_E_AC3, "audio/eac3" -> "E-AC-3 (Dolby Digital Plus)"
            MimeTypes.AUDIO_AC3, "audio/ac3" -> "AC-3 (Dolby Digital)"
            MimeTypes.AUDIO_AAC, "audio/mp4a-latm" -> "AAC"
            MimeTypes.AUDIO_OPUS, "audio/opus" -> "Opus"
            MimeTypes.AUDIO_DTS, "audio/vnd.dts" -> "DTS"
            MimeTypes.AUDIO_FLAC, "audio/flac" -> "FLAC"
            MimeTypes.AUDIO_VORBIS, "audio/vorbis" -> "Vorbis"
            else -> "AAC"
        }
    }

    private fun formatBitrate(bitrate: Int): String {
        if (bitrate <= 0) return ""
        return when {
            bitrate >= 1_000_000 -> String.format(Locale.US, "%.1f Mbps", bitrate / 1_000_000.0)
            bitrate >= 1_000 -> String.format(Locale.US, "%d kbps", bitrate / 1_000)
            else -> String.format(Locale.US, "%d bps", bitrate)
        }
    }
}
