package com.oam.zenithmovies.assistant.domain

import com.oam.zenithmovies.assistant.data.CountryDictionary
import com.oam.zenithmovies.assistant.data.CountryEntry
import com.oam.zenithmovies.assistant.data.DetectedGenreSpec
import com.oam.zenithmovies.assistant.data.FuzzyTextMatcher
import com.oam.zenithmovies.assistant.data.GenreDictionary
import com.oam.zenithmovies.assistant.data.KeywordAndMoodDetection
import com.oam.zenithmovies.assistant.data.KeywordDictionary
import com.oam.zenithmovies.assistant.data.KeywordEntry
import java.util.Calendar
import java.util.Locale

/**
 * Normalizes raw user queries: lowercase conversion, contraction expansion, punctuation cleanup,
 * extra whitespace removal, number-word normalization in temporal contexts, typo repair, and
 * lightweight singular/plural normalization.
 */
object QueryNormalizer {

    private val PUNCTUATION_REGEX = Regex("""[^\p{L}\p{N}\s'-]""")
    private val SPACE_REGEX = Regex("""\s+""")
    private val DECADE_APOSTROPHE_REGEX = Regex("""\b(\d{2,4})'s\b""")
    private val HYPHEN_YEAR_RANGE_REGEX = Regex("""\b(19\d{2}|20\d{2})\s*-\s*(19\d{2}|20\d{2})\b""")
    private val TIME_NUMBER_WORD_REGEX = Regex("""\b(last|past)\s+(two|three|four|five|six|seven|eight|nine|ten)\s+(years?)\b""")
    private val TOP_NUMBER_WORD_REGEX = Regex("""\b(top)\s+(five|ten|fifteen|twenty)\b""")

    private val NUMBER_WORDS = mapOf(
        "two" to "2", "three" to "3", "four" to "4", "five" to "5",
        "six" to "6", "seven" to "7", "eight" to "8", "nine" to "9",
        "ten" to "10", "fifteen" to "15", "twenty" to "20"
    )

    private val CONTRACTIONS = listOf(
        "aren't" to "are not",
        "isn't" to "is not",
        "doesn't" to "does not",
        "didn't" to "did not",
        "don't" to "do not",
        "won't" to "will not",
        "can't" to "cannot",
        "couldn't" to "could not",
        "wouldn't" to "would not",
        "shouldn't" to "should not",
        "i'm" to "i am",
        "i've" to "i have",
        "i'll" to "i will",
        "you're" to "you are",
        "they're" to "they are",
        "we're" to "we are",
        "it's" to "it is",
        "that's" to "that is",
        "what's" to "what is"
    )

    private val TYPO_AND_SYNONYM_MAP = mapOf(
        "moviess" to "movie",
        "movies" to "movie",
        "movis" to "movie",
        "movi" to "movie",
        "films" to "movie",
        "film" to "movie",
        "flicks" to "movie",
        "flick" to "movie",
        "cinema" to "movie",
        "actors" to "actor",
        "actresses" to "actor",
        "actress" to "actor",
        "directors" to "director",
        "horor" to "horror",
        "horrors" to "horror",
        "horrer" to "horror",
        "thrillers" to "thriller",
        "thrilers" to "thriller",
        "thrilr" to "thriller",
        "thriler" to "thriller",
        "comedies" to "comedy",
        "comdy" to "comedy",
        "mysteries" to "mystery",
        "documentaries" to "documentary",
        "documntary" to "documentary",
        "documentry" to "documentary",
        "indonesion" to "indonesian",
        "koreen" to "korean",
        "koreaan" to "korean",
        "koran" to "korean",
        "japenese" to "japanese",
        "japnese" to "japanese",
        "filipno" to "filipino",
        "phillipines" to "philippines",
        "zombies" to "zombie",
        "vampires" to "vampire",
        "werewolves" to "werewolf",
        "aliens" to "alien",
        "ghosts" to "ghost",
        "superheroes" to "superhero",
        "superheros" to "superhero",
        "robots" to "robot",
        "psycological" to "psychological",
        "bendng" to "bending",
        "recomend" to "recommend",
        "reccomend" to "recommend",
        "scifi" to "scifi",
        "sci-fi" to "scifi",
        "wanna" to "want to",
        "gimme" to "give me",
        "pls" to "please",
        "plz" to "please",
        "sum" to "some",
        "dont" to "do not"
    )

    private val SINGULARIZE_ALLOWLIST = setOf(
        "western", "fantasy", "action", "horror", "thriller", "drama", "adventure",
        "crime", "mystery", "demon", "slasher", "robot", "twist", "ending", "element",
        "rating", "lead", "vote", "classic", "filter", "year", "movie"
    )

    fun normalize(raw: String): Pair<String, List<String>> {
        var lower = raw.trim().lowercase(Locale.US)
        for ((from, to) in CONTRACTIONS) {
            lower = lower.replace(from, to)
        }
        lower = lower
            .replace("sci-fi", "scifi")
            .replace("rom-com", "romcom")
            .replace("rom com", "romcom")
            .replace("mind-bending", "mind bending")
            .replace("mind-blowing", "mind blowing")
            .replace("feel-good", "feel good")
            .replace("found-footage", "found footage")
            .replace("post-apocalyptic", "post apocalyptic")
            .replace("fast-paced", "fast paced")
        lower = DECADE_APOSTROPHE_REGEX.replace(lower) { "${it.groupValues[1]}s" }
        lower = HYPHEN_YEAR_RANGE_REGEX.replace(lower) { "${it.groupValues[1]} to ${it.groupValues[2]}" }
        lower = TIME_NUMBER_WORD_REGEX.replace(lower) { m ->
            "${m.groupValues[1]} ${NUMBER_WORDS[m.groupValues[2]] ?: m.groupValues[2]} ${m.groupValues[3]}"
        }
        lower = TOP_NUMBER_WORD_REGEX.replace(lower) { m ->
            "${m.groupValues[1]} ${NUMBER_WORDS[m.groupValues[2]] ?: m.groupValues[2]}"
        }
        lower = lower.replace('-', ' ')
        val cleaned = PUNCTUATION_REGEX.replace(lower, " ")
        val rawTokens = SPACE_REGEX.split(cleaned.trim()).filter { it.isNotBlank() }

        val expanded = mutableListOf<String>()
        for (token in rawTokens) {
            val mapped = TYPO_AND_SYNONYM_MAP[token] ?: singularizeSafe(token)
            mapped.split(' ').filter { it.isNotBlank() }.forEach { expanded.add(it) }
        }
        return expanded.joinToString(" ") to expanded
    }

    private fun singularizeSafe(token: String): String {
        if (token.length <= 4) return token
        if (token.endsWith("ies") && token.length > 5) {
            return token.dropLast(3) + "y"
        }
        if (token.endsWith("s") &&
            !token.endsWith("ss") &&
            !token.endsWith("us") &&
            !token.endsWith("is") &&
            token !in setOf("series", "philippines", "robotics", "politics", "adventures", "tom cruise", "cruise")
        ) {
            val trimmed = token.dropLast(1)
            if (trimmed in SINGULARIZE_ALLOWLIST) {
                return trimmed
            }
        }
        return token
    }
}

object NegationDetector {
    private val EXCLUDE_BEFORE_YEAR_REGEX = Regex("""\b(?:exclude|excluding|not|no)\s+(?:movie\s+)?before\s+(19\d{2}|20\d{2})\b""")
    private val NEGATION_PHRASE_REGEX = Regex("""\b(?:that\s+are\s+not|are\s+not|is\s+not|not|no|without|except|exclude|excluding|avoid|less)\s+([a-z]+(?:\s+[a-z]+)?)""")

    data class NegationResult(
        val textWithoutNegations: String,
        val excludedGenreIds: Set<Int>,
        val excludedKeywords: List<KeywordEntry>,
        val excludedCountryIsos: Set<String>,
        val overrideMinYear: Int? = null,
        val isNotBoringRequest: Boolean = false,
        val unsupportedExclusionNote: String? = null
    )

    fun extract(normalizedText: String): NegationResult {
        if (normalizedText.isBlank()) {
            return NegationResult(normalizedText, emptySet(), emptyList(), emptySet())
        }
        val excludedGenres = LinkedHashSet<Int>()
        val excludedKeywords = mutableListOf<KeywordEntry>()
        val excludedCountries = LinkedHashSet<String>()
        var overrideMinYear: Int? = null
        var isNotBoring = false
        var unsupportedNote: String? = null
        var stripped = normalizedText

        if (stripped.contains("not boring")) {
            isNotBoring = true
            stripped = stripped.replace(Regex("""\b(?:that\s+are\s+)?not\s+boring\b"""), " ")
        }

        if (Regex("""\b(?:exclude|excluding|without|not)\b.*\b(?:already\s+watched|watched)\b""").containsMatchIn(stripped)) {
            unsupportedNote = "Note: live discovery cannot exclude your personal watch history yet"
            stripped = stripped.replace(
                Regex("""\b(?:exclude|excluding|without)\s+(?:movie\s+)?(?:i\s+have\s+|that\s+i\s+have\s+|i\s+)?(?:already\s+)?watched\b"""),
                " "
            )
        }

        EXCLUDE_BEFORE_YEAR_REGEX.find(stripped)?.let { m ->
            val y = m.groupValues[1].toIntOrNull()
            if (y != null) {
                overrideMinYear = y
                stripped = stripped.replace(m.value, " ")
            }
        }

        NEGATION_PHRASE_REGEX.findAll(stripped).forEach { match ->
            val rawTarget = match.groupValues[1].trim()
            val targetTokens = rawTarget.split(' ').filter { it.isNotBlank() }

            // Skip negation of "old" in "not too old" -> handled cleanly by SortDetector/YearDetector
            if (rawTarget.startsWith("too old") || rawTarget == "old") return@forEach

            val countryMatch = CountryDictionary.detectCountry(rawTarget, targetTokens)
            val twoWordDirectGenres = detectDirectGenresOnly(rawTarget)
            val twoWordKw = KeywordDictionary.detectKeywordsAndMood(rawTarget, targetTokens).explicitKeywords

            if (countryMatch != null && targetTokens.size <= 2) {
                excludedCountries.add(countryMatch.isoCode)
                stripped = stripped.replace(match.value, " ")
            } else if (twoWordDirectGenres.isNotEmpty() || twoWordKw.isNotEmpty()) {
                excludedGenres.addAll(twoWordDirectGenres)
                excludedKeywords.addAll(twoWordKw)
                stripped = stripped.replace(match.value, " ")
            } else if (targetTokens.size == 2) {
                val singleToken = targetTokens.first()
                val singleCountry = CountryDictionary.detectCountry(singleToken, listOf(singleToken))
                val singleDirectGenres = detectDirectGenresOnly(singleToken)
                val singleKw = KeywordDictionary.detectKeywordsAndMood(singleToken, listOf(singleToken)).explicitKeywords
                if (singleCountry != null) {
                    excludedCountries.add(singleCountry.isoCode)
                    stripped = stripped.replace(Regex("""\b(?:that\s+are\s+not|are\s+not|not|no|without|except|exclude|excluding|avoid|less)\s+$singleToken\b"""), " ")
                } else if (singleDirectGenres.isNotEmpty() || singleKw.isNotEmpty()) {
                    excludedGenres.addAll(singleDirectGenres)
                    excludedKeywords.addAll(singleKw)
                    stripped = stripped.replace(Regex("""\b(?:that\s+are\s+not|are\s+not|not|no|without|except|exclude|excluding|avoid|less)\s+$singleToken\b"""), " ")
                }
            }
        }
        val cleaned = stripped.replace(Regex("""\s+"""), " ").trim()
        return NegationResult(
            textWithoutNegations = cleaned,
            excludedGenreIds = excludedGenres,
            excludedKeywords = excludedKeywords.distinctBy { it.canonicalName },
            excludedCountryIsos = excludedCountries,
            overrideMinYear = overrideMinYear,
            isNotBoringRequest = isNotBoring,
            unsupportedExclusionNote = unsupportedNote
        )
    }

    private fun detectDirectGenresOnly(phrase: String): Set<Int> {
        val padded = " $phrase "
        val result = LinkedHashSet<Int>()
        for (genre in GenreDictionary.ALL_GENRES) {
            if (genre.aliases.any { alias -> padded.contains(" $alias ") }) {
                result.add(genre.id)
            }
        }
        return result
    }
}

object YearDetector {
    private val BETWEEN_REGEX = Regex("""\b(?:between|from)\s+(19\d{2}|20\d{2})\s+(?:and|to|-)\s+(19\d{2}|20\d{2})\b""")
    private val COMPACT_RANGE_REGEX = Regex("""\b(19\d{2}|20\d{2})\s+(?:to|or|and|-)\s+(19\d{2}|20\d{2})\b""")
    private val AFTER_REGEX = Regex("""\b(?:after|since|from|newer than|later than|>)\s+(19\d{2}|20\d{2})\b""")
    private val PLUS_YEAR_REGEX = Regex("""\b(19\d{2}|20\d{2})\s+(?:onwards|and later|plus)\b""")
    private val BEFORE_REGEX = Regex("""\b(?:before|prior to|older than|earlier than|until|up to|<)\s+(19\d{2}|20\d{2})\b""")
    private val PAST_N_YEARS_REGEX = Regex("""\b(?:past|last)\s+(\d{1,2})\s+years?\b""")
    private val EXACT_REGEX = Regex("""\b(?:in|from|year|released|of)?\s*(19\d{2}|20\d{2})\b""")
    private val FULL_DECADE_REGEX = Regex("""\b(19\d0|20\d0)s?\b""")
    private val SHORT_DECADE_REGEX = Regex("""\b(50|60|70|80|90|00|10|20)s\b""")

    data class YearDetectionResult(
        val yearFilter: YearFilter? = null,
        val isContradictory: Boolean = false
    )

    fun detectYearFilter(normalizedText: String, overrideMinYear: Int? = null): YearFilter? =
        detectYearInternal(normalizedText, overrideMinYear).yearFilter

    fun detectYearInternal(normalizedText: String, overrideMinYear: Int? = null): YearDetectionResult {
        if (overrideMinYear != null) {
            return YearDetectionResult(YearFilter(minYear = overrideMinYear, displayLabel = "$overrideMinYear & Later"))
        }
        if (normalizedText.isBlank()) return YearDetectionResult()
        val currentYear = Calendar.getInstance().get(Calendar.YEAR)

        BETWEEN_REGEX.find(normalizedText)?.let { m ->
            val y1 = m.groupValues[1].toIntOrNull()
            val y2 = m.groupValues[2].toIntOrNull()
            if (y1 != null && y2 != null) {
                val low = minOf(y1, y2)
                val high = maxOf(y1, y2)
                return YearDetectionResult(YearFilter(minYear = low, maxYear = high, displayLabel = "$low–$high"))
            }
        }

        COMPACT_RANGE_REGEX.find(normalizedText)?.let { m ->
            val y1 = m.groupValues[1].toIntOrNull()
            val y2 = m.groupValues[2].toIntOrNull()
            if (y1 != null && y2 != null) {
                val low = minOf(y1, y2)
                val high = maxOf(y1, y2)
                return YearDetectionResult(YearFilter(minYear = low, maxYear = high, displayLabel = "$low–$high"))
            }
        }

        val padded = " $normalizedText "
        if (padded.contains(" this year ")) {
            return YearDetectionResult(YearFilter(exactYear = currentYear, displayLabel = "$currentYear"))
        }
        if (padded.contains(" last year ")) {
            val ly = currentYear - 1
            return YearDetectionResult(YearFilter(exactYear = ly, displayLabel = "$ly"))
        }
        if (padded.contains(" last decade ") || padded.contains(" past decade ")) {
            return YearDetectionResult(
                YearFilter(minYear = currentYear - 10, maxYear = currentYear, displayLabel = "Last Decade")
            )
        }
        PAST_N_YEARS_REGEX.find(normalizedText)?.let { m ->
            val n = m.groupValues[1].toIntOrNull()
            if (n != null && n in 1..40) {
                val start = (currentYear - n).coerceAtLeast(1920)
                return YearDetectionResult(YearFilter(minYear = start, maxYear = currentYear, displayLabel = "Past $n Years"))
            }
        }

        val afterMatch = if (padded.contains(" after ") || padded.contains(" since ") || padded.contains(" newer than ") || padded.contains(" later than ")) {
            AFTER_REGEX.find(normalizedText)?.groupValues?.get(1)?.toIntOrNull()
        } else null
        val beforeMatch = BEFORE_REGEX.find(normalizedText)?.groupValues?.get(1)?.toIntOrNull()

        if (afterMatch != null && beforeMatch != null) {
            val minY = afterMatch + 1
            val maxY = beforeMatch - 1
            return if (minY > maxY) {
                YearDetectionResult(
                    yearFilter = YearFilter(minYear = minY, maxYear = maxY, displayLabel = "After $afterMatch & Before $beforeMatch"),
                    isContradictory = true
                )
            } else {
                YearDetectionResult(YearFilter(minYear = minY, maxYear = maxY, displayLabel = "$minY–$maxY"))
            }
        }

        if (afterMatch != null) {
            return YearDetectionResult(YearFilter(minYear = afterMatch + 1, displayLabel = "After $afterMatch"))
        }

        PLUS_YEAR_REGEX.find(normalizedText)?.let { m ->
            val year = m.groupValues[1].toIntOrNull() ?: return YearDetectionResult()
            return YearDetectionResult(YearFilter(minYear = year, displayLabel = "$year & Later"))
        }

        if (beforeMatch != null) {
            return YearDetectionResult(YearFilter(maxYear = beforeMatch - 1, displayLabel = "Before $beforeMatch"))
        }

        EXACT_REGEX.find(normalizedText)?.let { m ->
            val year = m.groupValues[1].toIntOrNull() ?: return YearDetectionResult()
            return YearDetectionResult(YearFilter(exactYear = year, displayLabel = "$year"))
        }

        FULL_DECADE_REGEX.find(normalizedText)?.let { m ->
            val decadeStart = m.groupValues[1].toIntOrNull() ?: return YearDetectionResult()
            if (decadeStart in 1920..2020) {
                return YearDetectionResult(YearFilter(minYear = decadeStart, maxYear = decadeStart + 9, displayLabel = "${decadeStart}s"))
            }
        }

        SHORT_DECADE_REGEX.find(normalizedText)?.let { m ->
            val twoDigit = m.groupValues[1].toIntOrNull() ?: return YearDetectionResult()
            val startYear = if (twoDigit >= 50) 1900 + twoDigit else 2000 + twoDigit
            return YearDetectionResult(YearFilter(minYear = startYear, maxYear = startYear + 9, displayLabel = "${startYear}s"))
        }
        return YearDetectionResult()
    }
}

object RatingAndLimitDetector {
    private val RATING_ABOVE_REGEX = Regex("""\b(?:rating|rated|imdb|score)s?\s+(?:above|over|greater than|at least|more than|>=?)\s+(\d(?:\.\d)?)\b""")
    private val NUMERIC_PLUS_RATING_REGEX = Regex("""\b(\d(?:\.\d)?)\s*\+\s*(?:rating|rated)\b""")
    private val TOP_LIMIT_REGEX = Regex("""\btop\s+(\d{1,2})\b""")
    private val FEWER_VOTES_REGEX = Regex("""\b(?:fewer|less|low)\s+votes?\b""")

    data class RatingAndLimit(
        val minVoteAverage: Double? = null,
        val maxVoteCount: Int? = null,
        val resultLimit: Int? = null
    )

    fun detect(normalizedText: String): RatingAndLimit {
        val minRating = (RATING_ABOVE_REGEX.find(normalizedText)?.groupValues?.get(1)
            ?: NUMERIC_PLUS_RATING_REGEX.find(normalizedText)?.groupValues?.get(1))
            ?.toDoubleOrNull()
            ?.coerceIn(1.0, 9.5)
        val maxVotes = if (FEWER_VOTES_REGEX.containsMatchIn(normalizedText)) 3000 else null
        val limit = TOP_LIMIT_REGEX.find(normalizedText)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(1, 20)
        return RatingAndLimit(minVoteAverage = minRating, maxVoteCount = maxVotes, resultLimit = limit)
    }
}

object LanguageDetector {
    private val LANGUAGE_SPECS = listOf(
        LanguageFilter("en", "English"),
        LanguageFilter("hi", "Hindi"),
        LanguageFilter("ta", "Tamil"),
        LanguageFilter("te", "Telugu"),
        LanguageFilter("ml", "Malayalam"),
        LanguageFilter("kn", "Kannada"),
        LanguageFilter("bn", "Bengali"),
        LanguageFilter("mr", "Marathi"),
        LanguageFilter("pa", "Punjabi"),
        LanguageFilter("ur", "Urdu")
    )

    fun detectLanguage(normalizedText: String): LanguageFilter? {
        if (normalizedText.isBlank()) return null
        val padded = " $normalizedText "
        return LANGUAGE_SPECS.firstOrNull { spec ->
            padded.contains(" ${spec.displayName.lowercase(Locale.US)} ")
        }
    }
}

object SimilarityDetector {
    private val LIKE_REGEX = Regex("""\b(?:similar\s+in\s+genre\s+to|similar\s+to|movies?\s+like|more\s+like|something\s+like|if\s+i\s+liked?)\s+([a-z0-9][a-z0-9\s':-]{1,50})(?:\s*,?\s*(?:but|except)\b.*)?$""")
    private val TITLE_EXPLICIT_REGEX = Regex("""\b(?:with\s+the\s+title|movie\s+titled|titled)\s+"?([a-z0-9][a-z0-9\s':-]{0,40}?)"?(?:\s+and\s+show\s+me\s+similar.*)?$""")
    private val REFERENTIAL_TARGETS = setOf("that", "this", "these", "those", "them", "it", "same", "him", "her", "his", "that one", "these ones", "those ones")
    private val BROAD_UNSEARCHABLE_TITLES = setOf("the", "a", "an", "and", "of", "in", "to", "movie")

    data class SimilarityResult(
        val similarToTitle: String? = null,
        val clarificationPrompt: String? = null
    )

    fun detectSimilarTitle(normalizedText: String): String? = detect(normalizedText).similarToTitle

    fun detect(normalizedText: String): SimilarityResult {
        TITLE_EXPLICIT_REGEX.find(normalizedText)?.let { tm ->
            val rawQuoted = tm.groupValues[1].trim()
            if (rawQuoted in BROAD_UNSEARCHABLE_TITLES || rawQuoted.length < 2) {
                return SimilarityResult(
                    clarificationPrompt = "The title \"$rawQuoted\" is too broad to identify a single movie — try a fuller title like \"The Matrix\" or \"The Batman\"."
                )
            }
            if (normalizedText.contains("similar")) {
                return SimilarityResult(
                    similarToTitle = rawQuoted.split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.titlecase(Locale.US) } }
                )
            }
        }

        val m = LIKE_REGEX.find(normalizedText) ?: return SimilarityResult()
        val rawTitle = m.groupValues[1]
            .replace(Regex("""\b(?:movie|please|with|more|but|except|and)\b.*$"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (rawTitle.length < 2 || rawTitle in REFERENTIAL_TARGETS) return SimilarityResult()

        // Never treat a genre name ("Something like horror.") as a literal movie title!
        val isGenrePhrase = GenreDictionary.ALL_GENRES.any { g ->
            g.aliases.any { it == rawTitle } || g.canonicalName.equals(rawTitle, ignoreCase = true)
        }
        if (isGenrePhrase) return SimilarityResult()

        return SimilarityResult(
            similarToTitle = rawTitle.split(' ').joinToString(" ") { w ->
                w.replaceFirstChar { it.titlecase(Locale.US) }
            }
        )
    }
}

object FilterRemovalDetector {
    private val REMOVE_REGEX = Regex("""\b(?:remove|drop|clear|delete|without)\s+(?:the\s+)?(country|genre|year|date|keyword|mood|language|sort|rating|actor|director|cast|person|title)(?:\s+filter)?\b""")

    fun detectTargets(normalizedText: String): Set<RemoveFilterTarget> {
        if (!REMOVE_REGEX.containsMatchIn(normalizedText)) return emptySet()
        val targets = LinkedHashSet<RemoveFilterTarget>()
        REMOVE_REGEX.findAll(normalizedText).forEach { m ->
            when (m.groupValues[1]) {
                "country" -> targets.add(RemoveFilterTarget.COUNTRY)
                "genre" -> targets.add(RemoveFilterTarget.GENRE)
                "year", "date" -> targets.add(RemoveFilterTarget.YEAR)
                "keyword" -> targets.add(RemoveFilterTarget.KEYWORD)
                "mood" -> targets.add(RemoveFilterTarget.MOOD)
                "language" -> targets.add(RemoveFilterTarget.LANGUAGE)
                "sort", "rating" -> targets.add(RemoveFilterTarget.SORT)
                "actor", "director", "cast", "person" -> targets.add(RemoveFilterTarget.PERSON)
                "title" -> targets.add(RemoveFilterTarget.TITLE)
            }
        }
        return targets
    }
}

object ContextCoreferenceDetector {
    private val PERSON_PRONOUN_REGEX = Regex(
        """\b(?:him|his|her|hers|himself|herself|that actor|that actress|that director|this actor|this director|same actor|same director|that person|same person)\b"""
    )
    private val LIST_PRONOUN_REGEX = Regex("""\b(?:them|those|these|ones|one)\b""")

    private val MORE_TRIGGER_TOKENS = setOf("more", "another", "other", "next", "else", "continue", "again")
    private val MORE_STRIPPABLE_TOKENS = setOf(
        "show", "give", "me", "please", "some", "any", "the", "a", "an",
        "movie", "of", "with", "by", "for", "from", "in",
        "him", "his", "her", "hers", "himself", "herself", "them", "their", "theirs",
        "it", "this", "that", "these", "those", "same",
        "actor", "actress", "director", "person",
        "result", "results", "recommendation", "recommendations", "suggestion", "suggestions",
        "one", "ones", "page", "list", "keep", "going", "anything", "what", "load", "like",
        "can", "you", "find", "suggest", "see", "watch", "want", "to", "i", "pls"
    )

    fun detectRefersToActivePerson(normalizedText: String): Boolean =
        PERSON_PRONOUN_REGEX.containsMatchIn(normalizedText)

    fun detectRefersToActiveList(normalizedText: String): Boolean =
        LIST_PRONOUN_REGEX.containsMatchIn(normalizedText)

    fun isLoadMorePhrase(tokens: List<String>): Boolean {
        if (tokens.isEmpty()) return false
        val remaining = tokens.filterNot { it in MORE_STRIPPABLE_TOKENS }
        return remaining.isNotEmpty() && remaining.all { it in MORE_TRIGGER_TOKENS }
    }
}

object SortDetector {
    fun detectSortPreference(normalizedText: String): Pair<SortPreference, Boolean> {
        val padded = " $normalizedText "
        val hasNotOld = padded.contains(" not too old ") || padded.contains(" not old ")
        return when {
            padded.contains(" underrated ") || padded.contains(" hidden gem ") || padded.contains(" hidden gems ") ||
                padded.contains(" overlooked ") || padded.contains(" lesser known ") || padded.contains(" fewer vote ") ||
                padded.contains(" less vote ") ->
                SortPreference.UNDERRATED to false
            padded.contains(" latest ") || padded.contains(" newest ") || padded.contains(" recent ") ||
                padded.contains(" new release ") || padded.contains(" most recent ") ->
                SortPreference.LATEST_RELEASE to true
            !hasNotOld && (padded.contains(" oldest ") || padded.contains(" old ") || padded.contains(" classic ") ||
                padded.contains(" retro ") || padded.contains(" vintage ")) ->
                SortPreference.OLDEST_RELEASE to false
            padded.contains(" best ") || padded.contains(" top rated ") || padded.contains(" highest rated ") ||
                padded.contains(" highly rated ") || padded.contains(" good rating ") || padded.contains(" high rating ") ||
                padded.contains(" high audience rating ") || padded.contains(" sort by rating ") ||
                padded.contains(" sort them by rating ") || padded.contains(" by rating ") ||
                padded.contains(" ranked by rating ") || padded.contains(" greatest ") ||
                padded.contains(" acclaimed ") || Regex("""\btop\s+\d{1,2}\b""").containsMatchIn(normalizedText) ->
                SortPreference.TOP_RATED to false
            padded.contains(" popular ") || padded.contains(" trending ") || padded.contains(" famous ") || padded.contains(" hit ") ->
                SortPreference.MOST_POPULAR to false
            else -> SortPreference.RELEVANCE to false
        }
    }
}

object GenreDetector {
    fun detect(normalizedText: String, tokens: List<String>, moodAndKeywords: KeywordAndMoodDetection): List<DetectedGenreSpec> {
        val base = GenreDictionary.detectGenres(normalizedText, tokens).toMutableList()
        val alreadyIds = base.flatMapTo(HashSet()) { it.genreIds }

        for (kw in moodAndKeywords.explicitKeywords) {
            val missing = kw.impliedGenreIds.filter { it !in alreadyIds }
            if (missing.isNotEmpty() && base.none { it.genreIds.any { g -> g in kw.impliedGenreIds } }) {
                base.add(
                    DetectedGenreSpec(
                        genreIds = missing.toSet(),
                        displayNames = missing.mapNotNull { GenreDictionary.GENRE_NAME_BY_ID[it] },
                        matchAllInGroup = false
                    )
                )
                alreadyIds.addAll(missing)
            }
        }
        return base
    }
}

object CountryDetector {
    fun detect(normalizedText: String, tokens: List<String>): CountryEntry? =
        CountryDictionary.detectCountry(normalizedText, tokens)
}

object KeywordDetector {
    fun detect(normalizedText: String, tokens: List<String>): KeywordAndMoodDetection =
        KeywordDictionary.detectKeywordsAndMood(normalizedText, tokens)
}

data class ActorDetectionResult(
    val actors: List<String> = emptyList(),
    val directors: List<String> = emptyList(),
    val candidatePersonQuery: String? = null,
    val candidatePersonRole: PersonRoleHint = PersonRoleHint.ANY,
    val actorQueries: List<String> = emptyList(),
    val unmatchedPersonHint: String? = null
)

/**
 * Recognizes cast and directors from explicit/natural-language cues (`starring Tom Cruise`,
 * `directed by Christopher Nolan`, `both Brad Pitt and Leonardo DiCaprio`, `Christopher Nolan movies`)
 * while strictly blocking ordinary English sentence words, ratings, idioms, and abstract movie traits.
 */
object ActorDetector {

    private val GENERIC_PERSON_STOPWORDS = setOf(
        "actor", "actress", "cast", "star", "stars", "director", "someone", "anyone", "nobody",
        "him", "his", "her", "hers", "himself", "herself", "them", "their", "theirs",
        "this", "that", "these", "those", "same", "person",
        "indian actor", "korean actor", "japanese actor", "american actor",
        "british actor", "bollywood actor", "good actor", "favorite actor",
        "indonesian actor", "thai actor", "chinese actor", "movies", "movie"
    )

    private val NON_PERSON_CUE_WORDS = setOf(
        "lot", "lots", "suspense", "ghost", "ghosts", "twist", "twists", "mind", "blowing",
        "good", "rating", "ratings", "high", "highly", "audience", "critics", "score",
        "strong", "female", "male", "lead", "leads", "shocking", "unexpected", "surprise",
        "ending", "endings", "supernatural", "element", "elements", "alien", "aliens",
        "excellent", "fight", "choreography", "fewer", "less", "vote", "votes", "more",
        "family", "friend", "friends", "story", "acting", "title", "titled", "similar",
        "subtitle", "subtitles", "audio", "dub", "dubbed", "country", "genre", "time",
        "year", "decade", "different", "classic", "classics", "boring"
    )

    private val PRONOUN_CUE_REGEX = Regex(
        """^(?:him|his|her|hers|himself|herself|them|their|theirs|it|this|that|these|those|(?:that|this|same)\s+(?:actor|actress|director|person))$"""
    )

    private val DIRECTOR_CUE_REGEX = Regex("""\b(?:directed by|director|films? by|movies? by)\s+([a-z][a-z\s'-]{1,50})$""")
    private val STRICT_ACTOR_CUE_REGEX = Regex("""\b(?:starring|featuring|acted by|cast)\s+([a-z][a-z\s'-]{1,60})$""")
    private val SOFT_ACTOR_CUE_REGEX = Regex("""\b(?:movies?\s+with|movies?\s+of|films?\s+with|with)\s+([a-z][a-z\s'-]{1,50})$""")
    private val TRAILING_NOISE_REGEX = Regex("""\s+(?:after|before|between|from|in|released|excluding|except|without)\s+.*$""")

    private val GENERIC_SINGLE_VAGUE_WORDS = setOf(
        "movie", "movies", "film", "films", "cinema", "flick", "show", "series",
        "good", "great", "best", "nice", "cool", "awesome", "amazing", "bad",
        "new", "old", "latest", "recent", "scary", "funny", "sad", "happy",
        "boring", "interesting", "something", "anything", "everything", "nothing",
        "hello", "hi", "hey", "hii", "yo", "help", "thanks", "thank", "ok", "okay", "yes", "no",
        "south", "north", "east", "west", "dubbed", "dub", "audio", "subtitles", "subtitle",
        "ending", "twist", "rating", "time", "year", "years", "decade", "family", "friends",
        "first", "last", "most", "different", "classic", "sort", "rated", "will", "are", "onwards"
    )

    private val FILLER_TOKENS = setOf(
        "give", "me", "show", "suggest", "recommend", "find", "watch", "want", "to", "i", "im",
        "am", "is", "are", "was", "were", "be", "been", "being", "will", "would", "could", "should",
        "can", "may", "might", "must", "have", "has", "had", "do", "does", "did", "not", "no",
        "some", "good", "great", "any", "the", "a", "an", "of", "for", "with", "in", "on", "at",
        "and", "or", "movie", "please", "what", "about", "how", "only", "all", "ever", "time",
        "directed", "by", "starring", "featuring", "actor", "director", "make", "it",
        "something", "anything", "everything", "nothing", "someone", "anyone", "tonight", "this", "weekend",
        "year", "years", "past", "last", "decade", "ones", "one", "them", "these", "those", "top", "10",
        "best", "latest", "newest", "recent", "old", "older", "oldest", "classic", "popular", "famous",
        "trending", "underrated", "hidden", "gem", "gems", "released", "after", "before",
        "between", "from", "since", "now", "more", "most", "like", "similar", "both", "either",
        "him", "his", "her", "hers", "himself", "herself", "their", "theirs", "my", "your", "our", "its",
        "that", "which", "who", "whom", "where", "when", "why", "same", "other", "another", "next", "else", "again",
        "continue", "load", "result", "results", "page", "person", "library", "database", "collection",
        "south", "north", "east", "west", "dubbed", "dub", "audio", "subtitle", "subtitles",
        "ending", "twist", "plot", "rating", "story", "acting", "friends", "really", "very", "too", "quite",
        "just", "even", "also", "still", "already", "always", "never", "preferably", "mostly", "especially",
        "specifically", "actually", "perhaps", "maybe", "involving", "including", "include", "excluding", "exclude",
        "except", "avoid", "less", "fewer", "higher", "highest", "highly", "rated", "high", "low", "above", "below",
        "over", "under", "onwards", "first", "different", "instead", "instead", "remove", "drop", "clear", "reset",
        "filter", "country", "genre", "element", "elements", "theme", "themes", "mood", "vibe", "style", "tone",
        "combine", "combining", "based", "ranked", "ranking", "sort", "sorted", "sorting", "then", "but", "yet", "so",
        "while", "although", "though", "unless", "until", "into", "onto", "upon", "around", "through", "within",
        "during", "friendly", "strong", "female", "male", "lead", "choreography", "excellent", "unexpected",
        "lot", "lots", "shocking", "surprise", "dark", "deep", "deeply", "think", "feel", "scare", "laugh", "cry", "keep",
        "edge", "seat", "exist", "exists", "watched", "seen", "match", "matching", "available", "every",
        "audience", "critics", "vote", "plz", "pls", "thank", "thanks", "sum", "language", "titled", "title", "than"
    )

    private val CONVERSATIONAL_CLAUSE_WORDS = setOf(
        "combine", "involving", "preferably", "unexpected", "choreography", "excellent",
        "audience", "elements", "watched", "database", "library", "ranked", "fewer",
        "exists", "exist", "deeply", "boring"
    )

    fun detect(
        normalizedText: String,
        tokens: List<String>,
        knownActorsLowerToCanonical: Map<String, String>,
        knownDirectorsLowerToCanonical: Map<String, String>,
        genreSpecs: List<DetectedGenreSpec> = emptyList(),
        country: CountryEntry? = null,
        language: LanguageFilter? = null,
        yearFilter: YearFilter? = null,
        keywordsAndMood: KeywordAndMoodDetection = KeywordAndMoodDetection(emptyList(), null, emptySet()),
        similarToTitle: String? = null,
        skipResidualLookup: Boolean = false
    ): ActorDetectionResult {
        if (normalizedText.isBlank()) return ActorDetectionResult()

        val actors = LinkedHashSet<String>()
        val directors = LinkedHashSet<String>()

        val directorCueMatch = DIRECTOR_CUE_REGEX.find(normalizedText)
        val strictActorCueMatch = STRICT_ACTOR_CUE_REGEX.find(normalizedText)
        val softActorCueMatch = if (strictActorCueMatch == null && directorCueMatch == null) {
            SOFT_ACTOR_CUE_REGEX.find(normalizedText)
        } else null

        val hasDirectorCue = directorCueMatch != null
        val roleHint = when {
            hasDirectorCue -> PersonRoleHint.DIRECTOR
            strictActorCueMatch != null || softActorCueMatch != null -> PersonRoleHint.ACTOR
            else -> PersonRoleHint.ANY
        }

        // 1. Scan local index if supplied
        val padded = " $normalizedText "
        knownDirectorsLowerToCanonical.entries
            .sortedByDescending { it.key.length }
            .forEach { (normName, canonical) ->
                if (normName.length >= 4 && padded.contains(" $normName ")) {
                    if (hasDirectorCue || normName !in knownActorsLowerToCanonical) directors.add(canonical)
                }
            }
        knownActorsLowerToCanonical.entries
            .sortedByDescending { it.key.length }
            .forEach { (normName, canonical) ->
                if (normName.length >= 4 && padded.contains(" $normName ") && canonical !in directors) {
                    actors.add(canonical)
                }
            }
        if (actors.isNotEmpty() || directors.isNotEmpty()) {
            return ActorDetectionResult(
                actors = actors.toList(),
                directors = directors.toList(),
                candidatePersonQuery = directors.firstOrNull() ?: actors.firstOrNull(),
                candidatePersonRole = if (directors.isNotEmpty()) PersonRoleHint.DIRECTOR else PersonRoleHint.ACTOR
            )
        }

        // 2. Explicit person cue (`starring Tom Cruise`, `directed by Christopher Nolan`, `starring both Brad Pitt and Leonardo DiCaprio`)
        val strictCueRaw = directorCueMatch?.groupValues?.getOrNull(1)
            ?: strictActorCueMatch?.groupValues?.getOrNull(1)

        if (!strictCueRaw.isNullOrBlank()) {
            val cleanedStrict = TRAILING_NOISE_REGEX.replace(strictCueRaw, "")
                .replace(Regex("""\b(?:movie|film|action|horror|thriller|comedy|drama)\b"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()

            // Multi-actor ("both Brad Pitt and Leonardo DiCaprio" or "Brad Pitt and Leonardo DiCaprio")
            val multiNames = extractMultipleActorsIfPresent(cleanedStrict)
            if (multiNames.size >= 2) {
                return ActorDetectionResult(
                    actorQueries = multiNames,
                    candidatePersonRole = PersonRoleHint.ACTOR
                )
            }

            if (isValidCuePerson(cleanedStrict, country)) {
                val localDir = if (hasDirectorCue) fuzzyFindPerson(cleanedStrict, knownDirectorsLowerToCanonical) else null
                val localAct = if (!hasDirectorCue) fuzzyFindPerson(cleanedStrict, knownActorsLowerToCanonical) else null
                if (localDir != null) return ActorDetectionResult(directors = listOf(localDir), candidatePersonQuery = localDir, candidatePersonRole = PersonRoleHint.DIRECTOR)
                if (localAct != null) return ActorDetectionResult(actors = listOf(localAct), candidatePersonQuery = localAct, candidatePersonRole = PersonRoleHint.ACTOR)

                val titleCase = toTitleCase(cleanedStrict)
                return ActorDetectionResult(
                    candidatePersonQuery = titleCase,
                    candidatePersonRole = roleHint,
                    unmatchedPersonHint = cleanedStrict
                )
            }
        }

        // 2b. Soft "with ..." cue ONLY if every token looks like a clean person name (never "with lots of suspense", "with ghosts", etc.)
        val softCueRaw = softActorCueMatch?.groupValues?.getOrNull(1)
        if (!softCueRaw.isNullOrBlank()) {
            val cleanedSoft = TRAILING_NOISE_REGEX.replace(softCueRaw, "")
                .replace(Regex("""\s+"""), " ")
                .trim()
            val softTokens = cleanedSoft.split(' ').filter { it.isNotBlank() }
            val hasBlockedWord = softTokens.any { it in NON_PERSON_CUE_WORDS || it in FILLER_TOKENS }
            val triggersKeywordOrGenre = GenreDictionary.detectGenres(cleanedSoft, softTokens).isNotEmpty() ||
                KeywordDictionary.detectKeywordsAndMood(cleanedSoft, softTokens).explicitKeywords.isNotEmpty()
            if (!hasBlockedWord && !triggersKeywordOrGenre && isValidCuePerson(cleanedSoft, country)) {
                val titleCase = toTitleCase(cleanedSoft)
                return ActorDetectionResult(
                    candidatePersonQuery = titleCase,
                    candidatePersonRole = PersonRoleHint.ACTOR,
                    unmatchedPersonHint = cleanedSoft
                )
            }
        }

        // 3. Safe residual person/title detection (skipped for moods, filter-removal, complex narrative clauses, etc.)
        if (similarToTitle == null && !skipResidualLookup && !isLikelyConversationalSentence(tokens, keywordsAndMood)) {
            val residual = extractResidualPersonCandidate(tokens, genreSpecs, country, language, yearFilter, keywordsAndMood)
            if (residual != null) {
                return ActorDetectionResult(
                    candidatePersonQuery = residual,
                    candidatePersonRole = roleHint
                )
            }
        }

        return ActorDetectionResult()
    }

    private fun extractMultipleActorsIfPresent(cleaned: String): List<String> {
        val withoutBoth = cleaned.removePrefix("both ").trim()
        if (!withoutBoth.contains(" and ")) return emptyList()
        val parts = withoutBoth.split(Regex("""\s+and\s+"""))
            .map { it.trim() }
            .filter { part ->
                val pTokens = part.split(' ').filter { it.isNotBlank() }
                pTokens.size in 2..4 &&
                    pTokens.none { it in FILLER_TOKENS || it in NON_PERSON_CUE_WORDS }
            }
        return if (parts.size >= 2) parts.map(::toTitleCase) else emptyList()
    }

    private fun isValidCuePerson(cleaned: String, country: CountryEntry?): Boolean {
        if (cleaned.length < 4) return false
        if (PRONOUN_CUE_REGEX.matches(cleaned)) return false
        if (cleaned in GENERIC_PERSON_STOPWORDS) return false
        if (cleaned.endsWith(" actor") || cleaned.endsWith(" director")) return false
        if (country?.aliases?.any { it == cleaned } == true) return false
        val tokens = cleaned.split(' ').filter { it.isNotBlank() }
        if (tokens.all { it in NON_PERSON_CUE_WORDS || it in FILLER_TOKENS }) return false
        return true
    }

    private fun isLikelyConversationalSentence(tokens: List<String>, keywordsAndMood: KeywordAndMoodDetection): Boolean {
        if (tokens.any { it in CONVERSATIONAL_CLAUSE_WORDS }) return true
        if (keywordsAndMood.detectedMood != null && tokens.size >= 6) return true
        if (tokens.size >= 7 && tokens.any { it in setOf("am", "is", "are", "that", "who", "which", "can", "would", "could") }) {
            return true
        }
        return false
    }

    private fun extractResidualPersonCandidate(
        tokens: List<String>,
        genreSpecs: List<DetectedGenreSpec>,
        country: CountryEntry?,
        language: LanguageFilter?,
        yearFilter: YearFilter?,
        keywordsAndMood: KeywordAndMoodDetection
    ): String? {
        val blocked = HashSet<String>(FILLER_TOKENS)
        val detectedGenreIds = genreSpecs.flatMapTo(HashSet()) { it.genreIds }
        val detectedGenreDefs = GenreDictionary.ALL_GENRES.filter { it.id in detectedGenreIds }
        genreSpecs.flatMap { it.displayNames }.forEach { name ->
            name.lowercase(Locale.US).split(' ').forEach { blocked.add(it) }
        }
        detectedGenreDefs.flatMap { it.aliases }.forEach { alias ->
            alias.split(' ').forEach { blocked.add(it) }
        }
        for (tok in tokens) {
            if (tok.length >= 5 && detectedGenreDefs.any { g -> g.fuzzyTargets.any { !it.contains(' ') && FuzzyTextMatcher.isFuzzyTokenMatch(tok, it) } }) {
                blocked.add(tok)
            }
        }
        country?.aliases?.forEach { alias ->
            alias.split(' ').forEach { blocked.add(it) }
        }
        CountryDictionary.COUNTRIES.forEach { c ->
            blocked.add(c.demonym.lowercase(Locale.US))
            blocked.add(c.canonicalName.lowercase(Locale.US))
        }
        if (country != null) {
            tokens.filter { tok -> tok.length >= 5 && country.fuzzyTargets.any { FuzzyTextMatcher.isFuzzyTokenMatch(tok, it) } }
                .forEach { blocked.add(it) }
        }
        language?.displayName?.lowercase(Locale.US)?.let { blocked.add(it) }
        keywordsAndMood.explicitKeywords.flatMap { it.triggerPhrases }.forEach { phrase ->
            phrase.lowercase(Locale.US).replace('-', ' ').split(' ').forEach { blocked.add(it) }
        }
        keywordsAndMood.matchedTokens.forEach { blocked.add(it) }
        keywordsAndMood.detectedMood?.triggerPhrases?.forEach { phrase ->
            phrase.lowercase(Locale.US).replace('-', ' ').split(' ').forEach { blocked.add(it) }
        }

        val leftover = tokens.filter { tok ->
            tok !in blocked &&
                !(tok.length == 4 && tok.all { it.isDigit() }) &&
                !(yearFilter != null && tok.endsWith("s") && tok.dropLast(1).all { it.isDigit() }) &&
                !(yearFilter != null && tok.all { it.isDigit() })
        }
        val hasLetterContent = leftover.isNotEmpty() && leftover.any { tok -> tok.length >= 2 && tok.any { it.isLetter() } }
        val isVagueSingleWord = leftover.size == 1 && (leftover.first() in GENERIC_SINGLE_VAGUE_WORDS || leftover.first().length < 2)
        if (leftover.size in 1..4 &&
            hasLetterContent &&
            !isVagueSingleWord &&
            leftover.all { tok -> tok.all { ch -> ch.isLetterOrDigit() || ch == '\'' } }
        ) {
            return toTitleCase(leftover.joinToString(" "))
        }
        return null
    }

    private fun fuzzyFindPerson(candidate: String, lookup: Map<String, String>): String? {
        lookup[candidate]?.let { return it }
        val candTokens = candidate.split(' ').filter { it.isNotBlank() }
        if (candTokens.isEmpty()) return null
        for ((normName, canonical) in lookup) {
            val nameTokens = normName.split(' ').filter { it.isNotBlank() }
            if (nameTokens.size == candTokens.size && nameTokens.size >= 2) {
                val allClose = candTokens.zip(nameTokens).all { (c, n) -> FuzzyTextMatcher.isFuzzyTokenMatch(c, n) }
                if (allClose) return canonical
            }
        }
        return null
    }

    private fun toTitleCase(raw: String): String =
        raw.trim().split(Regex("""\s+""")).joinToString(" ") { w ->
            w.replaceFirstChar { it.titlecase(Locale.US) }
        }
}

object QueryIntentDetector {
    private val RESET_PHRASES = setOf(
        "reset", "clear", "clear search", "start over", "new search",
        "reset conversation", "reset filter", "reset filters", "reset all",
        "clear all filters", "clear all filter", "clear filters", "clear filter",
        "remove all filters", "remove all filter", "clear everything"
    )
    private val GREETING_PHRASES = setOf(
        "hi", "hello", "hey", "hii", "yo", "good morning", "good evening", "good afternoon"
    )
    private val HELP_PHRASES = setOf(
        "help", "what can you do", "how do you work", "example", "command"
    )
    private val INCOMPLETE_TERMS = setOf(
        "movie", "movies", "suggest", "recommend", "find", "watch", "good movie", "good", "something", "anything", "show me"
    )
    private val ADDITIVE_REFINE_LEADS = listOf(
        "only ", "also ", "include ", "add ", "make it ", "plus ", "and "
    )
    private val CHANGE_LEAD_CUES = listOf(
        "what about ", "how about ", "switch to ", "try ", "now show ", "show korean", "show japanese"
    )

    fun detectIntent(
        normalizedText: String,
        genres: List<DetectedGenreSpec>,
        country: CountryEntry?,
        language: LanguageFilter?,
        yearFilter: YearFilter?,
        keywordsAndMood: KeywordAndMoodDetection,
        personResult: ActorDetectionResult,
        similarToTitle: String?,
        sortPreference: SortPreference,
        minVoteAverage: Double?,
        maxVoteCount: Int?,
        excludedGenres: Set<Int>,
        excludedKeywords: List<KeywordEntry>,
        excludedCountries: Set<String>,
        removeTargets: Set<RemoveFilterTarget>,
        hasActiveSessionContext: Boolean,
        refersToActivePerson: Boolean = false,
        refersToActiveList: Boolean = false,
        isLoadMoreRequest: Boolean = false,
        hasActivePerson: Boolean = hasActiveSessionContext,
        isNotBoringRequest: Boolean = false,
        hasClarification: Boolean = false
    ): QueryIntentType {
        if (normalizedText.isBlank()) return QueryIntentType.INCOMPLETE
        if (normalizedText in RESET_PHRASES) return QueryIntentType.RESET
        if (normalizedText in GREETING_PHRASES) return QueryIntentType.GREETING
        if (HELP_PHRASES.any { normalizedText == it || normalizedText.contains(it) }) return QueryIntentType.HELP
        if (isNotBoringRequest && genres.isEmpty() && country == null && keywordsAndMood.detectedMood == null) {
            return QueryIntentType.INCOMPLETE
        }
        if (hasClarification) return QueryIntentType.INCOMPLETE
        if (hasActiveSessionContext && removeTargets.isNotEmpty()) {
            return QueryIntentType.REMOVE_FILTER
        }

        val hasPositiveOrExclusionFilter = genres.isNotEmpty() ||
            country != null ||
            language != null ||
            yearFilter != null ||
            keywordsAndMood.explicitKeywords.isNotEmpty() ||
            keywordsAndMood.detectedMood != null ||
            personResult.actors.isNotEmpty() ||
            personResult.directors.isNotEmpty() ||
            personResult.actorQueries.isNotEmpty() ||
            !personResult.candidatePersonQuery.isNullOrBlank() ||
            !similarToTitle.isNullOrBlank() ||
            minVoteAverage != null ||
            maxVoteCount != null ||
            excludedGenres.isNotEmpty() ||
            excludedKeywords.isNotEmpty() ||
            excludedCountries.isNotEmpty() ||
            sortPreference != SortPreference.RELEVANCE

        if (!hasPositiveOrExclusionFilter) {
            if (hasActiveSessionContext && (isLoadMoreRequest || (refersToActivePerson && hasActivePerson))) {
                return QueryIntentType.LOAD_MORE
            }
            if (personResult.unmatchedPersonHint != null) {
                return QueryIntentType.DISCOVER
            }
            if (normalizedText in INCOMPLETE_TERMS || normalizedText.split(' ').size <= 1) {
                return QueryIntentType.INCOMPLETE
            }
            return QueryIntentType.UNSUPPORTED
        }

        if (hasActiveSessionContext) {
            val padded = " $normalizedText "
            if (normalizedText.startsWith("all ")) {
                return QueryIntentType.DISCOVER
            }

            val startsWithChangeLead = CHANGE_LEAD_CUES.any { normalizedText.startsWith(it) } ||
                (padded.contains(" instead ") && !normalizedText.startsWith("only "))

            val hasOnlySort = sortPreference != SortPreference.RELEVANCE &&
                genres.isEmpty() && country == null && language == null && yearFilter == null &&
                keywordsAndMood.explicitKeywords.isEmpty() && keywordsAndMood.detectedMood == null &&
                personResult.actors.isEmpty() && personResult.directors.isEmpty() &&
                personResult.actorQueries.isEmpty() && personResult.candidatePersonQuery.isNullOrBlank() &&
                similarToTitle == null && minVoteAverage == null && maxVoteCount == null

            if (hasOnlySort && (
                    (refersToActivePerson && hasActivePerson) ||
                        refersToActiveList ||
                        normalizedText.startsWith("sort ") ||
                        normalizedText.startsWith("only ") ||
                        padded.contains(" first ") ||
                        normalizedText.split(' ').size <= 3
                    )
            ) {
                return QueryIntentType.CHANGE_SORT
            }

            if (startsWithChangeLead) {
                if (country != null && genres.isEmpty()) return QueryIntentType.CHANGE_COUNTRY
                if (genres.isNotEmpty() && country == null) return QueryIntentType.CHANGE_GENRE
            }

            val isNarrowYearOnly = yearFilter != null &&
                sortPreference == SortPreference.RELEVANCE &&
                genres.isEmpty() && country == null && language == null &&
                keywordsAndMood.explicitKeywords.isEmpty() && keywordsAndMood.detectedMood == null &&
                personResult.actors.isEmpty() && personResult.directors.isEmpty() &&
                personResult.actorQueries.isEmpty() && personResult.candidatePersonQuery.isNullOrBlank() &&
                similarToTitle == null

            val hasAdditiveLead = ADDITIVE_REFINE_LEADS.any { normalizedText.startsWith(it) } ||
                padded.endsWith(" too ")
            val isExplicitAlsoOrOnly = padded.contains(" only ") || padded.contains(" also ")

            if ((refersToActivePerson && hasActivePerson) ||
                isNarrowYearOnly ||
                hasAdditiveLead ||
                (isExplicitAlsoOrOnly && (genres.isEmpty() || country == null))
            ) {
                return QueryIntentType.REFINE_FILTER
            }
        }

        return QueryIntentType.DISCOVER
    }
}

object QueryFilterBuilder {
    fun build(
        genres: List<DetectedGenreSpec>,
        country: CountryEntry?,
        language: LanguageFilter?,
        yearFilter: YearFilter?,
        keywordsAndMood: KeywordAndMoodDetection,
        personResult: ActorDetectionResult,
        similarToTitle: String?,
        sortPreference: SortPreference,
        preferLatestWhenNoSort: Boolean,
        excludedGenreIds: Set<Int> = emptySet(),
        excludedKeywords: List<KeywordEntry> = emptyList(),
        excludedCountryIsos: Set<String> = emptySet(),
        minVoteAverage: Double? = null,
        maxVoteCount: Int? = null,
        resultLimit: Int? = null,
        isContradictoryDateRange: Boolean = false,
        unsupportedExclusionNote: String? = null
    ): QueryFilters {
        val resolvedSort = when {
            sortPreference != SortPreference.RELEVANCE -> sortPreference
            keywordsAndMood.detectedMood?.sortPreference != null -> keywordsAndMood.detectedMood.sortPreference
            else -> SortPreference.RELEVANCE
        }
        val positiveGenreIds = genres.flatMapTo(HashSet()) { it.genreIds }
        val sanitizedExcludedGenres = excludedGenreIds - positiveGenreIds
        return QueryFilters(
            genreSpecs = genres,
            country = country,
            language = language,
            yearFilter = yearFilter,
            keywords = keywordsAndMood.explicitKeywords,
            mood = keywordsAndMood.detectedMood,
            actors = personResult.actors,
            directors = personResult.directors,
            similarToTitle = similarToTitle,
            personQuery = personResult.candidatePersonQuery,
            personRoleHint = personResult.candidatePersonRole,
            actorQueries = personResult.actorQueries,
            sortPreference = resolvedSort,
            preferLatestWhenNoSort = preferLatestWhenNoSort,
            excludedGenreIds = sanitizedExcludedGenres,
            excludedKeywords = excludedKeywords,
            excludedCountryIsos = excludedCountryIsos,
            minVoteAverage = minVoteAverage,
            maxVoteCount = maxVoteCount,
            resultLimit = resultLimit,
            isContradictoryDateRange = isContradictoryDateRange,
            unsupportedExclusionNote = unsupportedExclusionNote
        )
    }
}

/**
 * Complete rule-based query understanding pipeline combining normalization, negation extraction,
 * facet detectors, intent classification, and filter construction — powering Live Online TMDB queries.
 */
object QueryParser {

    fun parse(
        rawQuery: String,
        knownActorsLowerToCanonical: Map<String, String> = emptyMap(),
        knownDirectorsLowerToCanonical: Map<String, String> = emptyMap(),
        hasActiveSessionContext: Boolean = false,
        hasActivePerson: Boolean = hasActiveSessionContext
    ): QueryParseOutput {
        val (normalized, tokens) = QueryNormalizer.normalize(rawQuery)
        val negationResult = NegationDetector.extract(normalized)
        val effectiveText = negationResult.textWithoutNegations
        val effectiveTokens = effectiveText.split(' ').filter { it.isNotBlank() }

        val removeTargets = if (hasActiveSessionContext) FilterRemovalDetector.detectTargets(normalized) else emptySet()
        val country = CountryDetector.detect(effectiveText, effectiveTokens)
        val language = LanguageDetector.detectLanguage(effectiveText)
        val yearRes = YearDetector.detectYearInternal(effectiveText, negationResult.overrideMinYear)
        val yearFilter = yearRes.yearFilter
        val simRes = SimilarityDetector.detect(effectiveText)
        val similarToTitle = simRes.similarToTitle
        val ratingAndLimit = RatingAndLimitDetector.detect(effectiveText)
        val keywordsAndMood = KeywordDetector.detect(effectiveText, effectiveTokens)
        val genres = GenreDetector.detect(effectiveText, effectiveTokens, keywordsAndMood)

        val personResult = if (removeTargets.isNotEmpty() || simRes.clarificationPrompt != null || yearRes.isContradictory) {
            ActorDetectionResult()
        } else {
            ActorDetector.detect(
                normalizedText = effectiveText,
                tokens = effectiveTokens,
                knownActorsLowerToCanonical = knownActorsLowerToCanonical,
                knownDirectorsLowerToCanonical = knownDirectorsLowerToCanonical,
                genreSpecs = genres,
                country = country,
                language = language,
                yearFilter = yearFilter,
                keywordsAndMood = keywordsAndMood,
                similarToTitle = similarToTitle,
                skipResidualLookup = negationResult.excludedGenreIds.isNotEmpty() ||
                    negationResult.excludedKeywords.isNotEmpty() ||
                    negationResult.excludedCountryIsos.isNotEmpty() ||
                    negationResult.isNotBoringRequest ||
                    ratingAndLimit.minVoteAverage != null ||
                    ratingAndLimit.maxVoteCount != null ||
                    ratingAndLimit.resultLimit != null
            )
        }

        val (sortPref, preferLatest) = SortDetector.detectSortPreference(effectiveText)
        val refersToActivePerson = hasActiveSessionContext && ContextCoreferenceDetector.detectRefersToActivePerson(normalized)
        val refersToActiveList = hasActiveSessionContext && ContextCoreferenceDetector.detectRefersToActiveList(normalized)
        val isLoadMoreRequest = hasActiveSessionContext && ContextCoreferenceDetector.isLoadMorePhrase(tokens)

        val intent = QueryIntentDetector.detectIntent(
            normalizedText = effectiveText.ifBlank { normalized },
            genres = genres,
            country = country,
            language = language,
            yearFilter = yearFilter,
            keywordsAndMood = keywordsAndMood,
            personResult = personResult,
            similarToTitle = similarToTitle,
            sortPreference = sortPref,
            minVoteAverage = ratingAndLimit.minVoteAverage,
            maxVoteCount = ratingAndLimit.maxVoteCount,
            excludedGenres = negationResult.excludedGenreIds,
            excludedKeywords = negationResult.excludedKeywords,
            excludedCountries = negationResult.excludedCountryIsos,
            removeTargets = removeTargets,
            hasActiveSessionContext = hasActiveSessionContext,
            refersToActivePerson = refersToActivePerson,
            refersToActiveList = refersToActiveList,
            isLoadMoreRequest = isLoadMoreRequest,
            hasActivePerson = hasActivePerson,
            isNotBoringRequest = negationResult.isNotBoringRequest,
            hasClarification = simRes.clarificationPrompt != null
        )

        val filters = QueryFilterBuilder.build(
            genres = genres,
            country = country,
            language = language,
            yearFilter = yearFilter,
            keywordsAndMood = keywordsAndMood,
            personResult = personResult,
            similarToTitle = similarToTitle,
            sortPreference = sortPref,
            preferLatestWhenNoSort = preferLatest,
            excludedGenreIds = negationResult.excludedGenreIds,
            excludedKeywords = negationResult.excludedKeywords,
            excludedCountryIsos = negationResult.excludedCountryIsos,
            minVoteAverage = ratingAndLimit.minVoteAverage,
            maxVoteCount = ratingAndLimit.maxVoteCount,
            resultLimit = ratingAndLimit.resultLimit,
            isContradictoryDateRange = yearRes.isContradictory,
            unsupportedExclusionNote = negationResult.unsupportedExclusionNote
        )

        return QueryParseOutput(
            rawQuery = rawQuery,
            normalizedQuery = normalized,
            tokens = tokens,
            intent = intent,
            filters = filters,
            unmatchedPersonHint = personResult.unmatchedPersonHint,
            refersToActivePerson = refersToActivePerson,
            isLoadMoreRequest = isLoadMoreRequest,
            removeTargets = removeTargets,
            clarificationPrompt = simRes.clarificationPrompt
        )
    }
}
