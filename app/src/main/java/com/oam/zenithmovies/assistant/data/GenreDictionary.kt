package com.oam.zenithmovies.assistant.data

import java.util.Locale
import kotlin.math.min

/**
 * Shared offline fuzzy string utilities used across dictionaries and query parsing.
 */
internal object FuzzyTextMatcher {

    fun damerauLevenshtein(a: String, b: String): Int {
        if (a == b) return 0
        val n = a.length
        val m = b.length
        if (n == 0) return m
        if (m == 0) return n

        val dp = Array(n + 1) { IntArray(m + 1) }
        for (i in 0..n) dp[i][0] = i
        for (j in 0..m) dp[0][j] = j

        for (i in 1..n) {
            for (j in 1..m) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var best = min(
                    min(dp[i - 1][j] + 1, dp[i][j - 1] + 1),
                    dp[i - 1][j - 1] + cost
                )
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                    best = min(best, dp[i - 2][j - 2] + cost)
                }
                dp[i][j] = best
            }
        }
        return dp[n][m]
    }

    /**
     * Conservative typo tolerance threshold by token length to catch misspellings
     * like "horor" or "indonesion" without colliding short words ("iran" vs "iron").
     */
    fun maxAllowedEdits(tokenLength: Int): Int = when {
        tokenLength <= 4 -> 0
        tokenLength <= 7 -> 1
        else -> 2
    }

    fun isFuzzyTokenMatch(queryToken: String, targetToken: String): Boolean {
        if (queryToken == targetToken) return true
        val maxEdits = maxAllowedEdits(min(queryToken.length, targetToken.length))
        if (maxEdits == 0) return false
        if (kotlin.math.abs(queryToken.length - targetToken.length) > maxEdits) return false
        return damerauLevenshtein(queryToken, targetToken) <= maxEdits
    }
}

data class GenreDefinition(
    val id: Int,
    val canonicalName: String,
    val aliases: List<String>,
    val fuzzyTargets: List<String> = listOf(canonicalName.lowercase(Locale.US))
)

data class DetectedGenreSpec(
    val genreIds: Set<Int>,
    val displayNames: List<String>,
    val matchAllInGroup: Boolean
)

/**
 * Complete local TMDB movie genre dictionary with synonyms, plural handling, and fuzzy matching.
 */
object GenreDictionary {

    val ACTION = GenreDefinition(28, "Action", listOf("action", "fight", "fighting", "brawl", "gunfight"))
    val ADVENTURE = GenreDefinition(12, "Adventure", listOf("adventure", "adventures", "quest", "expedition"))
    val ANIMATION = GenreDefinition(16, "Animation", listOf("animation", "animated", "anime", "cartoon", "cartoons"))
    val COMEDY = GenreDefinition(35, "Comedy", listOf("comedy", "comedies", "funny", "hilarious", "humor", "humour", "laugh", "sitcom"), listOf("comedy", "funny", "hilarious"))
    val CRIME = GenreDefinition(80, "Crime", listOf("crime", "crimes", "criminal", "gangster", "mafia", "mob", "underworld", "cartel"))
    val DOCUMENTARY = GenreDefinition(99, "Documentary", listOf("documentary", "documentaries", "docu", "docuseries", "nonfiction", "non fiction"), listOf("documentary"))
    val DRAMA = GenreDefinition(18, "Drama", listOf("drama", "dramas", "dramatic", "emotional", "biopic"))
    val FAMILY = GenreDefinition(10751, "Family", listOf("family", "family friendly", "kids", "children", "wholesome"))
    val FANTASY = GenreDefinition(14, "Fantasy", listOf("fantasy", "fantasies", "magic", "magical", "mythology", "wizard", "sword and sorcery"))
    val HISTORY = GenreDefinition(36, "History", listOf("history", "historical", "period piece", "period drama"))
    val HORROR = GenreDefinition(27, "Horror", listOf("horror", "horrors", "scary", "scare", "spooky", "creepy", "frightening", "terrifying", "chilling", "nightmare", "macabre"), listOf("horror", "scary", "spooky", "creepy"))
    val MUSIC = GenreDefinition(10402, "Music", listOf("music", "musical", "musicals", "concert", "band"))
    val MYSTERY = GenreDefinition(9648, "Mystery", listOf("mystery", "mysteries", "mysterious", "whodunit", "enigma"), listOf("mystery", "mysterious"))
    val ROMANCE = GenreDefinition(10749, "Romance", listOf("romance", "romantic", "love story", "love stories", "romcom", "rom com"), listOf("romance", "romantic"))
    val SCIENCE_FICTION = GenreDefinition(
        878,
        "Science Fiction",
        listOf("science fiction", "sci fi", "sci-fi", "scifi", "space movie", "space movies", "futuristic"),
        listOf("science fiction", "scifi", "futuristic")
    )
    val THRILLER = GenreDefinition(53, "Thriller", listOf("thriller", "thrillers", "suspense", "suspenseful", "edge of your seat", "edge of my seat", "tense"), listOf("thriller", "suspense", "suspenseful"))
    val WAR = GenreDefinition(10752, "War", listOf("war", "warfare", "battlefield", "combat", "ww2", "world war"))
    val WESTERN = GenreDefinition(37, "Western", listOf("western", "westerns", "cowboy", "cowboys", "frontier"))

    val ALL_GENRES: List<GenreDefinition> = listOf(
        ACTION, ADVENTURE, ANIMATION, COMEDY, CRIME, DOCUMENTARY, DRAMA, FAMILY, FANTASY,
        HISTORY, HORROR, MUSIC, MYSTERY, ROMANCE, SCIENCE_FICTION, THRILLER, WAR, WESTERN
    )

    val GENRE_NAME_BY_ID: Map<Int, String> = ALL_GENRES.associate { it.id to it.canonicalName }
    val GENRE_ID_BY_LOWER_NAME: Map<String, Int> = ALL_GENRES.associate { it.canonicalName.lowercase(Locale.US) to it.id }

    private data class CompoundSynonymRule(
        val phrases: List<String>,
        val genres: List<GenreDefinition>,
        val matchAllInGroup: Boolean
    )

    private val COMPOUND_RULES = listOf(
        CompoundSynonymRule(
            phrases = listOf("detective", "detective movie", "detective story", "sleuth"),
            genres = listOf(MYSTERY, CRIME),
            matchAllInGroup = false
        ),
        CompoundSynonymRule(
            phrases = listOf("superhero", "super hero", "comic book", "mcu", "dc"),
            genres = listOf(ACTION, ADVENTURE),
            matchAllInGroup = false
        ),
        CompoundSynonymRule(
            phrases = listOf("romcom", "rom com", "romantic comedy"),
            genres = listOf(ROMANCE, COMEDY),
            matchAllInGroup = false
        ),
        CompoundSynonymRule(
            phrases = listOf("action comedy", "buddy cop"),
            genres = listOf(ACTION, COMEDY),
            matchAllInGroup = true
        ),
        CompoundSynonymRule(
            phrases = listOf("horror comedy"),
            genres = listOf(HORROR, COMEDY),
            matchAllInGroup = true
        ),
        CompoundSynonymRule(
            phrases = listOf("zombie", "zombies", "undead"),
            genres = listOf(HORROR),
            matchAllInGroup = true
        ),
        CompoundSynonymRule(
            phrases = listOf("vampire", "vampires", "werewolf", "werewolves", "slasher", "haunted house", "exorcism", "possession", "demonic", "folk horror", "body horror", "survival horror", "found footage"),
            genres = listOf(HORROR),
            matchAllInGroup = true
        ),
        CompoundSynonymRule(
            phrases = listOf("space", "outer space", "space exploration", "alien", "aliens", "cyberpunk", "multiverse", "time travel", "artificial intelligence", "robotics", "dystopian", "post apocalyptic", "post-apocalyptic"),
            genres = listOf(SCIENCE_FICTION),
            matchAllInGroup = true
        ),
        CompoundSynonymRule(
            phrases = listOf("serial killer", "conspiracy", "psychological thriller"),
            genres = listOf(THRILLER),
            matchAllInGroup = true
        ),
        CompoundSynonymRule(
            phrases = listOf("crime thriller"),
            genres = listOf(CRIME, THRILLER),
            matchAllInGroup = true
        ),
        CompoundSynonymRule(
            phrases = listOf("martial arts", "kung fu", "spy", "espionage", "heist", "military"),
            genres = listOf(ACTION),
            matchAllInGroup = false
        )
    )

    /**
     * Extracts matching genres using exact normalized phrases first, then fuzzy token fallback.
     * Each returned [DetectedGenreSpec] preserves whether all IDs are required or any in a synonym group.
     */
    fun detectGenres(normalizedText: String, tokens: List<String>): List<DetectedGenreSpec> {
        if (normalizedText.isBlank()) return emptyList()
        val padded = " $normalizedText "
        val specs = mutableListOf<DetectedGenreSpec>()
        val coveredGenreIds = HashSet<Int>()

        fun addSpec(genres: List<GenreDefinition>, matchAllInGroup: Boolean) {
            val ids = genres.map { it.id }.toSet()
            if (ids.isEmpty()) return
            // Avoid redundant duplicate specs for the same single genre
            if (ids.size == 1 && coveredGenreIds.containsAll(ids)) return
            coveredGenreIds.addAll(ids)
            specs.add(
                DetectedGenreSpec(
                    genreIds = ids,
                    displayNames = genres.map { it.canonicalName },
                    matchAllInGroup = matchAllInGroup
                )
            )
        }

        // 1. Direct canonical + alias phrase matches
        for (genre in ALL_GENRES) {
            if (genre.id == WAR.id && padded.contains(" world war z ")) continue
            val matched = genre.aliases.any { alias -> padded.contains(" $alias ") }
            if (matched) {
                addSpec(listOf(genre), matchAllInGroup = true)
            }
        }

        // 2. Compound domain/subgenre-to-genre rules (e.g. detective -> Mystery/Crime, zombie -> Horror)
        for (rule in COMPOUND_RULES) {
            val matched = rule.phrases.any { phrase -> padded.contains(" $phrase ") }
            if (matched) {
                // Only add if none of its genres was already explicitly added with higher specificity,
                // unless this is a multi-genre disjunction not yet covered
                val unseen = rule.genres.filter { it.id !in coveredGenreIds }
                if (unseen.isNotEmpty() && coveredGenreIds.none { it in rule.genres.map { g -> g.id } }) {
                    addSpec(rule.genres, rule.matchAllInGroup)
                }
            }
        }

        // 3. Fuzzy single-token matching for typos like "horor", "thrilr", "comdy"
        for (token in tokens) {
            if (token.length < 5) continue
            for (genre in ALL_GENRES) {
                if (genre.id in coveredGenreIds) continue
                val fuzzyHit = genre.fuzzyTargets.any { target ->
                    !target.contains(' ') && FuzzyTextMatcher.isFuzzyTokenMatch(token, target)
                }
                if (fuzzyHit) {
                    addSpec(listOf(genre), matchAllInGroup = true)
                }
            }
        }

        return specs
    }
}
