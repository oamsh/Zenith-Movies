package com.oam.zenithmovies.assistant.data

import com.oam.zenithmovies.assistant.domain.SortPreference
import java.util.Locale

data class KeywordEntry(
    val canonicalName: String,
    val triggerPhrases: List<String>,
    val matchTerms: List<String>,
    val impliedGenreIds: Set<Int> = emptySet(),
    val fuzzyTargets: List<String> = triggerPhrases.filter { !it.contains(' ') && it.length >= 6 }
)

data class MoodProfile(
    val label: String,
    val triggerPhrases: List<String>,
    val preferredGenreIds: Set<Int>,
    val boostKeywords: List<String>,
    val sortPreference: SortPreference? = null
)

data class KeywordAndMoodDetection(
    val explicitKeywords: List<KeywordEntry>,
    val detectedMood: MoodProfile?,
    val extraImpliedGenreIds: Set<Int>,
    val matchedTokens: Set<String> = emptySet()
)

/**
 * Local subgenre, thematic keyword, and mood discovery dictionary.
 * Supports multi-word subgenres ("found footage", "space exploration", "haunted house")
 * and mood-based prompts ("disturbing", "blow my mind", "relaxing").
 */
object KeywordDictionary {

    val KEYWORDS: List<KeywordEntry> = listOf(
        // Horror
        KeywordEntry(
            canonicalName = "Supernatural",
            triggerPhrases = listOf("supernatural", "ghost", "ghosts"),
            matchTerms = listOf("supernatural", "ghost", "spirit", "entity", "haunting", "haunted", "curse", "cursed", "occult", "paranormal"),
            impliedGenreIds = setOf(GenreDictionary.HORROR.id),
            fuzzyTargets = listOf("supernatural")
        ),
        KeywordEntry(
            canonicalName = "Paranormal",
            triggerPhrases = listOf("paranormal"),
            matchTerms = listOf("paranormal", "supernatural", "poltergeist", "ghost", "seance", "apparition", "haunted"),
            impliedGenreIds = setOf(GenreDictionary.HORROR.id)
        ),
        KeywordEntry(
            canonicalName = "Possession",
            triggerPhrases = listOf("possession", "possessed", "exorcism", "exorcist"),
            matchTerms = listOf("possess", "possession", "possessed", "exorcism", "exorcist", "demon", "demonic", "devil"),
            impliedGenreIds = setOf(GenreDictionary.HORROR.id)
        ),
        KeywordEntry(
            canonicalName = "Found Footage",
            triggerPhrases = listOf("found footage", "found-footage"),
            matchTerms = listOf("found footage", "camcorder", "footage", "tapes", "recorded", "documentary crew"),
            impliedGenreIds = setOf(GenreDictionary.HORROR.id)
        ),
        KeywordEntry(
            canonicalName = "Slasher",
            triggerPhrases = listOf("slasher"),
            matchTerms = listOf("slasher", "masked killer", "stalk", "stab", "massacre", "killer", "murderer", "blade"),
            impliedGenreIds = setOf(GenreDictionary.HORROR.id)
        ),
        KeywordEntry(
            canonicalName = "Psychological",
            triggerPhrases = listOf("psychological", "mind bending", "mind-bending", "mindbending"),
            matchTerms = listOf("psychological", "mind", "sanity", "paranoia", "hallucination", "delusion", "obsession", "trauma", "psyche", "identity", "reality"),
            impliedGenreIds = emptySet()
        ),
        KeywordEntry(
            canonicalName = "Demonic",
            triggerPhrases = listOf("demonic", "demon", "demons", "devil", "satanic"),
            matchTerms = listOf("demon", "demonic", "devil", "satan", "hell", "infernal", "evil spirit"),
            impliedGenreIds = setOf(GenreDictionary.HORROR.id)
        ),
        KeywordEntry(
            canonicalName = "Haunted House",
            triggerPhrases = listOf("haunted house", "haunted", "mansion"),
            matchTerms = listOf("haunted", "house", "mansion", "estate", "ghost", "spirit", "curse"),
            impliedGenreIds = setOf(GenreDictionary.HORROR.id)
        ),
        KeywordEntry(
            canonicalName = "Folk Horror",
            triggerPhrases = listOf("folk horror", "folklore", "pagan", "ritual", "cult"),
            matchTerms = listOf("folk", "folklore", "ritual", "cult", "pagan", "village", "tradition", "witch", "curse"),
            impliedGenreIds = setOf(GenreDictionary.HORROR.id)
        ),
        KeywordEntry(
            canonicalName = "Body Horror",
            triggerPhrases = listOf("body horror", "mutation", "grotesque"),
            matchTerms = listOf("body", "flesh", "mutation", "mutate", "transform", "substance", "parasite", "infection", "grotesque", "experiment"),
            impliedGenreIds = setOf(GenreDictionary.HORROR.id)
        ),
        KeywordEntry(
            canonicalName = "Survival Horror",
            triggerPhrases = listOf("survival horror"),
            matchTerms = listOf("survive", "survival", "trapped", "isolated", "outpost", "stranded", "hunt"),
            impliedGenreIds = setOf(GenreDictionary.HORROR.id)
        ),
        KeywordEntry(
            canonicalName = "Zombie",
            triggerPhrases = listOf("zombie", "zombies", "undead", "outbreak"),
            matchTerms = listOf("zombie", "undead", "outbreak", "infected", "virus", "plague", "flesh eating"),
            impliedGenreIds = setOf(GenreDictionary.HORROR.id)
        ),
        KeywordEntry(
            canonicalName = "Vampire",
            triggerPhrases = listOf("vampire", "vampires", "dracula"),
            matchTerms = listOf("vampire", "dracula", "blood", "immortal", "fang", "nosferatu"),
            impliedGenreIds = setOf(GenreDictionary.HORROR.id)
        ),
        KeywordEntry(
            canonicalName = "Werewolf",
            triggerPhrases = listOf("werewolf", "werewolves", "lycan"),
            matchTerms = listOf("werewolf", "lycan", "wolf", "full moon", "beast"),
            impliedGenreIds = setOf(GenreDictionary.HORROR.id)
        ),

        // Sci-Fi
        KeywordEntry(
            canonicalName = "Space",
            triggerPhrases = listOf("space", "outer space", "cosmos", "galactic"),
            matchTerms = listOf("space", "cosmos", "galaxy", "orbit", "starship", "spaceship", "astronaut", "planet", "moon", "mars", "universe"),
            impliedGenreIds = setOf(GenreDictionary.SCIENCE_FICTION.id)
        ),
        KeywordEntry(
            canonicalName = "Space Exploration",
            triggerPhrases = listOf("space exploration", "space adventure", "space adventures", "interstellar"),
            matchTerms = listOf("space", "astronaut", "mission", "expedition", "planet", "starship", "spacecraft", "voyage", "cosmos", "mars", "orbit", "galaxy", "interstellar"),
            impliedGenreIds = setOf(GenreDictionary.SCIENCE_FICTION.id)
        ),
        KeywordEntry(
            canonicalName = "Alien",
            triggerPhrases = listOf("alien", "aliens", "extraterrestrial", "ufo"),
            matchTerms = listOf("alien", "extraterrestrial", "ufo", "invader", "invasion", "creature", "otherworldly"),
            impliedGenreIds = setOf(GenreDictionary.SCIENCE_FICTION.id)
        ),
        KeywordEntry(
            canonicalName = "Time Travel",
            triggerPhrases = listOf("time travel", "time loop", "timeloop"),
            matchTerms = listOf("time travel", "time loop", "timeline", "past", "future", "paradox", "chrono", "century", "temporal"),
            impliedGenreIds = setOf(GenreDictionary.SCIENCE_FICTION.id)
        ),
        KeywordEntry(
            canonicalName = "Artificial Intelligence",
            triggerPhrases = listOf("artificial intelligence", "ai"),
            matchTerms = listOf("artificial intelligence", "android", "robot", "algorithm", "machine", "conscious", "synthetic", "a.i.", "cyber"),
            impliedGenreIds = setOf(GenreDictionary.SCIENCE_FICTION.id)
        ),
        KeywordEntry(
            canonicalName = "Robotics",
            triggerPhrases = listOf("robotics", "robot", "robots", "android", "cyborg", "mech"),
            matchTerms = listOf("robot", "robotics", "android", "cyborg", "machine", "mech", "automaton"),
            impliedGenreIds = setOf(GenreDictionary.SCIENCE_FICTION.id)
        ),
        KeywordEntry(
            canonicalName = "Dystopian",
            triggerPhrases = listOf("dystopian", "dystopia"),
            matchTerms = listOf("dystopian", "dystopia", "totalitarian", "regime", "oppressed", "rebellion", "authoritarian", "wasteland", "society"),
            impliedGenreIds = setOf(GenreDictionary.SCIENCE_FICTION.id)
        ),
        KeywordEntry(
            canonicalName = "Cyberpunk",
            triggerPhrases = listOf("cyberpunk"),
            matchTerms = listOf("cyberpunk", "cyber", "neon", "hacker", "virtual reality", "neural", "megacity", "dystopia"),
            impliedGenreIds = setOf(GenreDictionary.SCIENCE_FICTION.id)
        ),
        KeywordEntry(
            canonicalName = "Multiverse",
            triggerPhrases = listOf("multiverse", "parallel universe", "alternate reality"),
            matchTerms = listOf("multiverse", "parallel universe", "dimension", "alternate reality", "timeline", "portal"),
            impliedGenreIds = setOf(GenreDictionary.SCIENCE_FICTION.id)
        ),
        KeywordEntry(
            canonicalName = "Post-Apocalyptic",
            triggerPhrases = listOf("post apocalyptic", "post-apocalyptic", "apocalypse", "apocalyptic", "wasteland"),
            matchTerms = listOf("apocalyptic", "apocalypse", "wasteland", "collapse", "survivor", "ruins", "extinction"),
            impliedGenreIds = setOf(GenreDictionary.SCIENCE_FICTION.id)
        ),

        // Thriller
        KeywordEntry(
            canonicalName = "Psychological Thriller",
            triggerPhrases = listOf("psychological thriller", "psychological thrillers"),
            matchTerms = listOf("psychological", "mind", "paranoia", "obsess", "suspicion", "twist", "sanity", "memory", "identity"),
            impliedGenreIds = setOf(GenreDictionary.THRILLER.id)
        ),
        KeywordEntry(
            canonicalName = "Crime Thriller",
            triggerPhrases = listOf("crime thriller", "crime thrillers"),
            matchTerms = listOf("crime", "detective", "murder", "cartel", "investigation", "heist", "police", "criminal"),
            impliedGenreIds = setOf(GenreDictionary.CRIME.id, GenreDictionary.THRILLER.id)
        ),
        KeywordEntry(
            canonicalName = "Serial Killer",
            triggerPhrases = listOf("serial killer", "serial killers"),
            matchTerms = listOf("serial killer", "killer", "murderer", "murders", "victims", "hunt", "psycho"),
            impliedGenreIds = setOf(GenreDictionary.THRILLER.id)
        ),
        KeywordEntry(
            canonicalName = "Investigation",
            triggerPhrases = listOf("investigation", "detective", "whodunit", "forensic"),
            matchTerms = listOf("investigat", "detective", "clue", "inspector", "police", "agent", "murder", "case", "suspect"),
            impliedGenreIds = setOf(GenreDictionary.MYSTERY.id)
        ),
        KeywordEntry(
            canonicalName = "Suspense",
            triggerPhrases = listOf("suspense", "suspenseful"),
            matchTerms = listOf("suspense", "tense", "secret", "danger", "hunt", "trap", "twist"),
            impliedGenreIds = setOf(GenreDictionary.THRILLER.id)
        ),
        KeywordEntry(
            canonicalName = "Conspiracy",
            triggerPhrases = listOf("conspiracy", "cover up"),
            matchTerms = listOf("conspiracy", "government", "secret", "cover-up", "corruption", "shadow", "agency"),
            impliedGenreIds = setOf(GenreDictionary.THRILLER.id)
        ),

        // Action
        KeywordEntry(
            canonicalName = "Martial Arts",
            triggerPhrases = listOf("martial arts", "kung fu", "karate", "hand to hand"),
            matchTerms = listOf("martial", "kung fu", "fighter", "combat", "dojo", "master", "assassin", "warrior"),
            impliedGenreIds = setOf(GenreDictionary.ACTION.id)
        ),
        KeywordEntry(
            canonicalName = "Superhero",
            triggerPhrases = listOf("superhero", "superheroes", "super hero"),
            matchTerms = listOf("superhero", "superpower", "hero", "vigilante", "mutant", "powers", "save the world", "avengers", "spider"),
            impliedGenreIds = setOf(GenreDictionary.ACTION.id, GenreDictionary.ADVENTURE.id)
        ),
        KeywordEntry(
            canonicalName = "Spy",
            triggerPhrases = listOf("spy", "espionage", "secret agent"),
            matchTerms = listOf("spy", "espionage", "agent", "mission", "intelligence", "cia", "mi6", "undercover", "operative"),
            impliedGenreIds = setOf(GenreDictionary.ACTION.id)
        ),
        KeywordEntry(
            canonicalName = "Military",
            triggerPhrases = listOf("military", "army", "special forces", "commando", "soldier"),
            matchTerms = listOf("military", "army", "soldier", "mission", "squad", "commando", "marine", "war", "battle"),
            impliedGenreIds = setOf(GenreDictionary.ACTION.id)
        ),
        KeywordEntry(
            canonicalName = "Heist",
            triggerPhrases = listOf("heist", "robbery", "caper"),
            matchTerms = listOf("heist", "robbery", "vault", "steal", "crew", "thief", "bank", "score"),
            impliedGenreIds = setOf(GenreDictionary.ACTION.id, GenreDictionary.CRIME.id)
        ),
        KeywordEntry(
            canonicalName = "Survival",
            triggerPhrases = listOf("survival"),
            matchTerms = listOf("survive", "survival", "stranded", "wilderness", "escape", "deadly"),
            impliedGenreIds = emptySet()
        )
    )

    val MOODS: List<MoodProfile> = listOf(
        MoodProfile(
            label = "Disturbing & Intense",
            triggerPhrases = listOf("disturbing", "messed up", "unsettling", "creepy", "twisted", "dark and disturbing", "dark and gritty", "nightmare fuel"),
            preferredGenreIds = setOf(GenreDictionary.HORROR.id, GenreDictionary.THRILLER.id),
            boostKeywords = listOf("psychological", "trauma", "obsess", "sinister", "haunt", "murder", "dark", "brutal", "twist", "nightmare")
        ),
        MoodProfile(
            label = "Mind-Bending",
            triggerPhrases = listOf("blow my mind", "mind blowing", "mind-blowing", "mind bending", "mind-bending", "clever", "plot twist", "twist ending", "shocking ending", "unexpected ending", "unexpected endings", "brain teaser", "brainy", "think deeply", "thought provoking"),
            preferredGenreIds = setOf(GenreDictionary.MYSTERY.id, GenreDictionary.THRILLER.id, GenreDictionary.SCIENCE_FICTION.id),
            boostKeywords = listOf("reality", "dream", "time", "memory", "multiverse", "secret", "identity", "mind", "twist", "conspiracy"),
            sortPreference = SortPreference.TOP_RATED
        ),
        MoodProfile(
            label = "Relaxing & Feel-Good",
            triggerPhrases = listOf("relaxing", "chill", "cozy", "feel good", "feel-good", "lighthearted", "uplifting", "comfort", "family night", "date night"),
            preferredGenreIds = setOf(GenreDictionary.COMEDY.id, GenreDictionary.FAMILY.id, GenreDictionary.ANIMATION.id, GenreDictionary.ROMANCE.id, GenreDictionary.MUSIC.id),
            boostKeywords = listOf("friend", "family", "heartwarming", "love", "journey", "music", "laugh", "dream", "joy"),
            sortPreference = SortPreference.TOP_RATED
        ),
        MoodProfile(
            label = "Emotional & Moving",
            triggerPhrases = listOf("emotional", "tearjerker", "make me cry", "sad", "deep", "heartbreaking"),
            preferredGenreIds = setOf(GenreDictionary.DRAMA.id, GenreDictionary.ROMANCE.id),
            boostKeywords = listOf("love", "loss", "family", "life", "struggle", "memory", "grief"),
            sortPreference = SortPreference.TOP_RATED
        ),
        MoodProfile(
            label = "Adrenaline & Hype",
            triggerPhrases = listOf("adrenaline", "fast paced", "fast-paced", "intense action", "epic", "hype"),
            preferredGenreIds = setOf(GenreDictionary.ACTION.id, GenreDictionary.ADVENTURE.id, GenreDictionary.THRILLER.id),
            boostKeywords = listOf("mission", "battle", "chase", "fight", "impossible", "save", "race"),
            sortPreference = SortPreference.MOST_POPULAR
        )
    )

    fun detectKeywordsAndMood(normalizedText: String, tokens: List<String>): KeywordAndMoodDetection {
        if (normalizedText.isBlank()) {
            return KeywordAndMoodDetection(emptyList(), null, emptySet())
        }
        val padded = " $normalizedText "
        val matchedKeywords = LinkedHashMap<String, KeywordEntry>()
        val extraGenres = LinkedHashSet<Int>()

        // Longest phrases first so "space exploration" takes priority alongside "space"
        val ordered = KEYWORDS.sortedByDescending { k -> k.triggerPhrases.maxOfOrNull { it.length } ?: 0 }
        for (kw in ordered) {
            val hit = kw.triggerPhrases.any { phrase ->
                val cleanPhrase = phrase.replace('-', ' ')
                padded.contains(" $cleanPhrase ")
            }
            if (hit) {
                // Skip standalone "Space" if "Space Exploration" already matched
                if (kw.canonicalName == "Space" && matchedKeywords.containsKey("Space Exploration")) continue
                // Skip standalone "Psychological" if "Psychological Thriller" already matched
                if (kw.canonicalName == "Psychological" && matchedKeywords.containsKey("Psychological Thriller")) continue
                matchedKeywords[kw.canonicalName] = kw
                extraGenres.addAll(kw.impliedGenreIds)
            }
        }

        // Fuzzy fallback for longer single-word subgenres (e.g. "supernatral", "cyberpnk", "psycological")
        val matchedFuzzyTokens = LinkedHashSet<String>()
        for (token in tokens) {
            if (token.length < 6) continue
            for (kw in KEYWORDS) {
                if (matchedKeywords.containsKey(kw.canonicalName)) continue
                if (kw.canonicalName == "Space" && matchedKeywords.containsKey("Space Exploration")) continue
                if (kw.canonicalName == "Psychological" && matchedKeywords.containsKey("Psychological Thriller")) continue
                val fuzzyHit = kw.fuzzyTargets.any { target -> FuzzyTextMatcher.isFuzzyTokenMatch(token, target) }
                if (fuzzyHit) {
                    matchedKeywords[kw.canonicalName] = kw
                    extraGenres.addAll(kw.impliedGenreIds)
                    matchedFuzzyTokens.add(token)
                }
            }
        }

        val mood = MOODS.firstOrNull { m ->
            m.triggerPhrases.any { phrase ->
                padded.contains(" ${phrase.replace('-', ' ')} ")
            }
        }

        return KeywordAndMoodDetection(
            explicitKeywords = matchedKeywords.values.toList(),
            detectedMood = mood,
            extraImpliedGenreIds = extraGenres,
            matchedTokens = matchedFuzzyTokens
        )
    }
}
