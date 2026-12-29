# Assistant Dictionaries (`com.oam.zenithmovies.assistant.data`)

## Overview
Offline dictionary and fuzzy text matching datasets powering rule-based query understanding for Zenith Assistant. Maps natural-language phrases, demonyms, cinema terms, TMDB movie genre IDs, subgenre keywords, and mood profiles into structured matching rules.

## Interface
- `[CountryDictionary.kt:CountryEntry]` — Data model holding `isoCode`, `canonicalName`, `demonym`, `aliases`, and `fuzzyTargets`.
- `[CountryDictionary.kt:CountryDictionary]` — Exposes `COUNTRIES`, `findByIso`, and `detectCountry(normalizedText, tokens)`.
- `[GenreDictionary.kt:FuzzyTextMatcher]` — Internal Damerau-Levenshtein fuzzy matcher (`damerauLevenshtein`, `maxAllowedEdits`, `isFuzzyTokenMatch`).
- `[GenreDictionary.kt:GenreDefinition]`, `[GenreDictionary.kt:DetectedGenreSpec]` — Genre metadata and grouped match constraint (`matchAllInGroup`).
- `[GenreDictionary.kt:GenreDictionary]` — Exposes 18 TMDB genre constants (`ACTION` through `WESTERN`), `ALL_GENRES`, `GENRE_NAME_BY_ID`, `GENRE_ID_BY_LOWER_NAME`, and `detectGenres(normalizedText, tokens)`.
- `[KeywordDictionary.kt:KeywordEntry]`, `[KeywordDictionary.kt:MoodProfile]`, `[KeywordDictionary.kt:KeywordAndMoodDetection]` — Models for thematic subgenre keywords and mood profiles.
- `[KeywordDictionary.kt:KeywordDictionary]` — Exposes `KEYWORDS`, `MOODS`, and `detectKeywordsAndMood(normalizedText, tokens)`.

## Invariants
- `[CountryDictionary.kt:CountryDictionary]` — Country detection strictly matches explicit country/demonym/cinema aliases and never infers country from spoken language; `"us"` only matches in explicit forms (`" from us "`, `" us movie"`, `" us film"`), and `TITLE_EXEMPTIONS_FOR_US` (e.g., `"captain america"`, `"american psycho"`) suppress US country extraction when matched as movie titles.
- `[GenreDictionary.kt:FuzzyTextMatcher]` — Edit distance tolerance is bounded by token length (`<= 4` chars: 0 edits, `5..7` chars: 1 edit, `>= 8` chars: 2 edits) to avoid short-word collisions.
- `[GenreDictionary.kt:GenreDictionary]` — `" world war z "` is explicitly exempted from matching `WAR` (`10752`); longer/explicit phrases take precedence before compound rules (`COMPOUND_RULES`) and fuzzy single-token fallbacks.
- `[KeywordDictionary.kt:KeywordDictionary]` — `detectKeywordsAndMood` evaluates longest trigger phrases first and suppresses standalone `"Space"` when `"Space Exploration"` matched, and standalone `"Psychological"` when `"Psychological Thriller"` matched.

## Side Effects
- None

## Verification
- Run: `./gradlew testDebugUnitTest`
