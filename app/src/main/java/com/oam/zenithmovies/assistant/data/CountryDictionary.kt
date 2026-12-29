package com.oam.zenithmovies.assistant.data

import java.util.Locale

data class CountryEntry(
    val isoCode: String,
    val canonicalName: String,
    val demonym: String,
    val aliases: List<String>,
    val fuzzyTargets: List<String> = aliases.filter { !it.contains(' ') && it.length >= 5 }
)

/**
 * Comprehensive local country dictionary mapping nationalities, country names, and cinema terms
 * to strict ISO 3166-1 alpha-2 codes and normalized country names.
 * Country filtering ALWAYS matches stored movie metadata (originCountry / productionCountries),
 * never guessing country from spoken language.
 */
object CountryDictionary {

    val COUNTRIES: List<CountryEntry> = listOf(
        CountryEntry(
            isoCode = "ID",
            canonicalName = "Indonesia",
            demonym = "Indonesian",
            aliases = listOf("indonesia", "indonesian", "indo")
        ),
        CountryEntry(
            isoCode = "KR",
            canonicalName = "South Korea",
            demonym = "Korean",
            aliases = listOf("south korea", "korea", "korean", "k movie", "k movies", "kdrama"),
            fuzzyTargets = listOf("korea", "korean")
        ),
        CountryEntry(
            isoCode = "JP",
            canonicalName = "Japan",
            demonym = "Japanese",
            aliases = listOf("japan", "japanese", "j horror", "jhorror"),
            fuzzyTargets = listOf("japan", "japanese")
        ),
        CountryEntry(
            isoCode = "CN",
            canonicalName = "China",
            demonym = "Chinese",
            aliases = listOf("china", "chinese", "mainland china")
        ),
        CountryEntry(
            isoCode = "IN",
            canonicalName = "India",
            demonym = "Indian",
            aliases = listOf("india", "indian", "bollywood", "tollywood", "kollywood", "mollywood")
        ),
        CountryEntry(
            isoCode = "US",
            canonicalName = "United States of America",
            demonym = "American",
            aliases = listOf("united states", "united states of america", "usa", "us", "u s", "u s a", "american", "america", "hollywood"),
            fuzzyTargets = listOf("american", "america", "hollywood")
        ),
        CountryEntry(
            isoCode = "GB",
            canonicalName = "United Kingdom",
            demonym = "British",
            aliases = listOf("united kingdom", "uk", "u k", "british", "britain", "great britain", "england"),
            fuzzyTargets = listOf("british", "britain", "england")
        ),
        CountryEntry(
            isoCode = "FR",
            canonicalName = "France",
            demonym = "French",
            aliases = listOf("france", "french")
        ),
        CountryEntry(
            isoCode = "ES",
            canonicalName = "Spain",
            demonym = "Spanish",
            aliases = listOf("spain", "spanish")
        ),
        CountryEntry(
            isoCode = "IT",
            canonicalName = "Italy",
            demonym = "Italian",
            aliases = listOf("italy", "italian")
        ),
        CountryEntry(
            isoCode = "DE",
            canonicalName = "Germany",
            demonym = "German",
            aliases = listOf("germany", "german")
        ),
        CountryEntry(
            isoCode = "TH",
            canonicalName = "Thailand",
            demonym = "Thai",
            aliases = listOf("thailand", "thai"),
            fuzzyTargets = listOf("thailand")
        ),
        CountryEntry(
            isoCode = "PH",
            canonicalName = "Philippines",
            demonym = "Filipino",
            aliases = listOf("philippines", "philippine", "filipino", "pinoy")
        ),
        CountryEntry(
            isoCode = "TR",
            canonicalName = "Turkey",
            demonym = "Turkish",
            aliases = listOf("turkey", "turkiye", "turkish")
        ),
        CountryEntry(
            isoCode = "IR",
            canonicalName = "Iran",
            demonym = "Iranian",
            aliases = listOf("iran", "iranian", "persia", "persian")
        ),
        CountryEntry(
            isoCode = "MX",
            canonicalName = "Mexico",
            demonym = "Mexican",
            aliases = listOf("mexico", "mexican")
        ),
        CountryEntry(
            isoCode = "AU",
            canonicalName = "Australia",
            demonym = "Australian",
            aliases = listOf("australia", "australian", "aussie")
        ),
        CountryEntry(
            isoCode = "CA",
            canonicalName = "Canada",
            demonym = "Canadian",
            aliases = listOf("canada", "canadian")
        ),
        CountryEntry(
            isoCode = "RU",
            canonicalName = "Russia",
            demonym = "Russian",
            aliases = listOf("russia", "russian")
        ),
        CountryEntry(
            isoCode = "SE",
            canonicalName = "Sweden",
            demonym = "Swedish",
            aliases = listOf("sweden", "swedish")
        ),
        CountryEntry(
            isoCode = "NO",
            canonicalName = "Norway",
            demonym = "Norwegian",
            aliases = listOf("norway", "norwegian")
        )
    )

    private val BY_ISO: Map<String, CountryEntry> = COUNTRIES.associateBy { it.isoCode }

    fun findByIso(isoCode: String): CountryEntry? =
        BY_ISO[isoCode.trim().uppercase(Locale.US)]

    private val TITLE_EXEMPTIONS_FOR_US = listOf(
        "captain america", "american psycho", "american sniper", "american pie", "american hustle", "american beauty"
    )

    /**
     * Detects an explicit country filter via exact phrase matching followed by safe fuzzy matching
     * (so "indonesion", "koreen", "japenese", "filipno" resolve reliably).
     */
    fun detectCountry(normalizedText: String, tokens: List<String>): CountryEntry? {
        if (normalizedText.isBlank()) return null
        val padded = " $normalizedText "
        val skipUsForTitleExemption = TITLE_EXEMPTIONS_FOR_US.any { padded.contains(" $it ") }

        // Prioritize longer multi-word aliases before short 2-char codes like "us"/"uk"
        val orderedAliases = COUNTRIES
            .flatMap { entry -> entry.aliases.map { alias -> alias to entry } }
            .sortedByDescending { it.first.length }

        for ((alias, entry) in orderedAliases) {
            if (alias == "us" && !padded.contains(" from us ") && !padded.contains(" us movie") && !padded.contains(" us film")) {
                continue
            }
            if (entry.isoCode == "US" && skipUsForTitleExemption) {
                continue
            }
            if (padded.contains(" $alias ")) {
                return entry
            }
        }

        // Fuzzy fallback on tokens >= 5 chars
        for (token in tokens) {
            if (token.length < 5) continue
            for (entry in COUNTRIES) {
                if (entry.isoCode == "US" && skipUsForTitleExemption) continue
                if (entry.fuzzyTargets.any { target -> FuzzyTextMatcher.isFuzzyTokenMatch(token, target) }) {
                    return entry
                }
            }
        }
        return null
    }
}
