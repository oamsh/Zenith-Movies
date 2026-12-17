package com.oam.zenithmovies.data.provider

import java.text.Normalizer
import java.util.Locale

/**
 * Robust title, year, and trailer/clip validation utility across all streaming providers.
 * Prevents wrong-movie playback (e.g. Bodyguard 2011 vs Bodyguard 2020/2024/Hitman's Bodyguard)
 * and trailer/clip playback (e.g. 2-3 minute promos, music videos, teasers on MovieBox).
 */
object TitleMatcher {

    private val FLUFF_TOKENS = setOf(
        // Articles & prepositions & conjunctions
        "the", "a", "an", "and", "or", "of", "in", "on", "at", "to", "for", "with", "by", "from", "aka",
        // Studios & Platforms
        "marvel", "marvels", "disney", "disneys", "pixar", "dc", "sony", "warner", "universal",
        "paramount", "netflix", "hulu", "amazon", "prime", "apple", "hbo", "zee5", "hotstar", "sonyliv", "jiocinema",
        // Languages
        "hindi", "english", "tamil", "telugu", "korean", "chinese", "bengali", "malayalam",
        "kannada", "marathi", "gujarati", "punjabi", "urdu", "french", "spanish", "arabic",
        "russian", "german", "italian", "japanese", "indonesia", "indonesian", "thai", "malay",
        "malaysian", "tagalog", "filipino", "vietnamese", "cantonese", "mandarin", "turkish",
        "polish", "dutch", "swedish", "norwegian", "danish", "finnish", "greek", "hebrew",
        "persian", "portuguese",
        // Audio descriptors
        "dual", "multi", "audio", "org", "original", "dubs", "dubbed", "dub", "sub", "subs",
        "subtitles", "esub", "esubs", "msub", "msubs",
        // Quality / Source
        "1080p", "720p", "480p", "2160p", "4k", "uhd", "hd", "fhd", "sd", "bluray", "bdrip",
        "brrip", "webdl", "webrip", "web", "dl", "hdtv", "dvd", "dvdrip", "remux", "imax", "proper", "repack",
        // Codecs / Formats
        "x264", "x265", "hevc", "10bit", "8bit", "avc", "aac", "ac3", "ddp", "ddp5", "dd5", "dts", "atmos", "mp4", "mkv",
        // Editions & Fluff
        "full", "movie", "film", "cinema", "download", "watch", "online", "free", "extended",
        "uncut", "remastered", "special", "collector", "collectors", "edition", "version", "cut",
        "directors", "theatrical", "series", "webseries", "season", "episode", "episodes", "part",
        "complete", "all", "official", "now", "dnsp", "fps"
    )

    private val SEQUEL_TOKENS = setOf(
        "1", "2", "3", "4", "5", "6", "7", "8", "9",
        "i", "ii", "iii", "iv", "v", "vi", "vii", "viii", "ix", "x"
    )

    private val TRAILER_KEYWORDS = listOf(
        "trailer", "teaser", "theme song", "soundtrack", "music video",
        "fight scene", "clip with captions", "clip)", "fan film",
        "behind the scenes", "tribute", "promo", "ost", "short film",
        "sneak peek", "sample", "preview"
    )

    /**
     * Checks if a title indicates a trailer, teaser, music video, or short promo.
     */
    fun isTrailerOrClip(rawTitle: String): Boolean {
        val lower = rawTitle.lowercase(Locale.ROOT)
        return TRAILER_KEYWORDS.any { lower.contains(it) }
    }

    /**
     * Extracts significant semantic tokens from a title, removing 4-digit years and common fluff/tag words.
     * Safeguards pure stop-word titles ("From", "The Cut", "Online") and year-only titles ("1917", "1923", "2012")
     * so they never collapse to an empty token list, and folds Unicode diacritics ("Shōgun" -> "shogun").
     */
    fun cleanTitleTokens(title: String): List<String> {
        val asciiFolded = Normalizer.normalize(title, Normalizer.Form.NFD)
            .replace(Regex("""\p{Mn}+"""), "")
        val withoutSeasonOrEpisode = asciiFolded
            .replace(Regex("""\b(?:Season|S)\s*\d+(\s*[-–—&]\s*\d+)?\b""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""\b(?:Episode|Ep|E)\s*\d+\b""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""\b\d+fps\b""", RegexOption.IGNORE_CASE), " ")
        val withoutBrackets = withoutSeasonOrEpisode
            .replace(Regex("""\{[^{}]*\}"""), " ")
            .replace(Regex("""\[[^\[\]]*\]"""), " ")
        val rawTokens = withoutBrackets.lowercase(Locale.ROOT)
            .replace(Regex("""[\[\](){}|•–—:\-_,./\\+]"""), " ")
            .replace(Regex("""[^a-z0-9\s]"""), "")
            .split(Regex("""\s+"""))
            .filter { it.isNotBlank() }
        if (rawTokens.isEmpty()) return emptyList()

        val yearStripped = rawTokens.filterNot { Regex("""^(?:19\d{2}|20\d{2})$""").matches(it) }
        val baseForFluff = if (yearStripped.isNotEmpty()) yearStripped else rawTokens

        val nonFluff = baseForFluff.filter { !FLUFF_TOKENS.contains(it) }
        return if (nonFluff.isNotEmpty()) nonFluff else baseForFluff
    }

    /**
     * Checks if [foundTitle] accurately matches [expectedTitle].
     * Rejects trailers/clips, sequels, and completely different movies with extra major nouns/qualifiers
     * (e.g. "Hitman's Bodyguard" vs "Bodyguard", "Spider-Man 2" vs "Spider-Man").
     */
    fun isTitleMatch(expectedTitle: String, foundTitle: String, isTv: Boolean = false): Boolean {
        if (isTrailerOrClip(foundTitle)) return false

        val expTokens = cleanTitleTokens(expectedTitle)
        val foundTokens = cleanTitleTokens(foundTitle)

        if (expTokens.isEmpty() || foundTokens.isEmpty()) return false

        // Every expected core token should be present in foundTokens
        val allExpPresent = expTokens.all { foundTokens.contains(it) }
        if (!allExpPresent) return false

        if (!isTv) {
            // Sequel check for movies only: if foundTokens has sequel number but expTokens does not, or vice versa
            val expSequels = expTokens.filter { SEQUEL_TOKENS.contains(it) }
            val foundSequels = foundTokens.filter { SEQUEL_TOKENS.contains(it) }
            if (expSequels != foundSequels) {
                return false
            }

            // Extra non-fluff tokens check:
            val extraTokens = foundTokens.filter { !expTokens.contains(it) }
            if (extraTokens.isNotEmpty()) {
                // For short titles (<= 3 words), allow NO extra significant tokens
                if (expTokens.size <= 3) {
                    return false
                }
                // For longer titles, allow at most 1 minor extra token if total tokens >= 5
                if (extraTokens.size > 1 || expTokens.size < 5) {
                    return false
                }
            }
        }

        return true
    }

    /**
     * Checks whether [foundText] has a year consistent with [expectedYear].
     * For movies (`isTv = false`), enforces strict ±1 year tolerance.
     * For multi-season TV series (`isTv = true`), OTT catalogs frequently display the latest season year,
     * so any year >= `expectedYear - 1` is treated as compatible.
     */
    fun isYearConsistent(expectedYear: String, foundText: String, isTv: Boolean = false): Boolean {
        val exp = expectedYear.take(4).toIntOrNull() ?: return true
        val yearMatches = Regex("""\b(19\d{2}|20\d{2})\b""").findAll(foundText)
            .mapNotNull { it.value.toIntOrNull() }
            .toList()

        if (yearMatches.isEmpty()) return true

        return if (isTv) {
            yearMatches.any { it >= exp - 1 }
        } else {
            yearMatches.any { Math.abs(it - exp) <= 1 }
        }
    }
}
