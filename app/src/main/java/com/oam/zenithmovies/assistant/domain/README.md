# Assistant Domain (`com.oam.zenithmovies.assistant.domain`)

## Overview
Core query-parsing, conversation context, local search/ranking, and live TMDB discovery engine for Zenith Assistant. Translates natural-language user turns into structured `QueryFilters`, manages multi-turn refinements and pagination, executes real-time TMDB queries, and ranks results without external LLM or chatbot APIs.

## Interface
- `[QueryIntent.kt:QueryIntentType]`, `[QueryIntent.kt:RemoveFilterTarget]`, `[QueryIntent.kt:SortPreference]`, `[QueryIntent.kt:YearFilter]` — Intent types, removable facet targets, sort modes, and release-year matching/closeness scoring (`matches`, `closenessScore`).
- `[QueryFilters.kt:PersonRoleHint]`, `[QueryFilters.kt:LanguageFilter]`, `[QueryFilters.kt:QueryFilters]`, `[QueryFilters.kt:QueryParseOutput]`, `[QueryFilters.kt:LocalMovieRecord]`, `[QueryFilters.kt:ScoreBreakdown]`, `[QueryFilters.kt:ScoredMovieRecommendation]`, `[QueryFilters.kt:AssistantCatalogStats]` — Filter state (`hasAnyFilter`, `hasContentFilter`, `activeBadgeLabels`), parse output, unified movie record, and scored recommendation types.
- `[QueryParser.kt:QueryNormalizer]`, `[QueryParser.kt:NegationDetector]`, `[QueryParser.kt:YearDetector]`, `[QueryParser.kt:RatingAndLimitDetector]`, `[QueryParser.kt:LanguageDetector]`, `[QueryParser.kt:SimilarityDetector]`, `[QueryParser.kt:FilterRemovalDetector]`, `[QueryParser.kt:ContextCoreferenceDetector]`, `[QueryParser.kt:SortDetector]`, `[QueryParser.kt:GenreDetector]`, `[QueryParser.kt:CountryDetector]`, `[QueryParser.kt:KeywordDetector]`, `[QueryParser.kt:ActorDetectionResult]`, `[QueryParser.kt:ActorDetector]`, `[QueryParser.kt:QueryIntentDetector]`, `[QueryParser.kt:QueryFilterBuilder]` — Modular rule-based parsing pipeline components.
- `[QueryParser.kt:QueryParser]` — Entry point `parse(rawQuery, knownActorsLowerToCanonical, knownDirectorsLowerToCanonical, hasActiveSessionContext, hasActivePerson)`.
- `[ConversationContext.kt:ConversationContextManager]` — Session state holder exposing `activeFilters`, `lastIntent`, `lastQuery`, `currentPage`, `shownMovieIds`, `hasActiveContext`, `applyParsedTurn`, `syncResolvedFilters`, `recordShownMovies`, `updateFiltersDirectly`, and `reset`.
- `[MovieSearchEngine.kt:LocalMovieLibrary]`, `[MovieSearchEngine.kt:MovieSearchEngine]` — Offline cache indexing (`buildLibraryFromSnapshot`, `buildLibraryFromRecords`) and strict conjunctive filter matcher (`search`, `matchesAllFilters`, `matchesCountryMetadata`, `matchesKeyword`, `parseYear`).
- `[RecommendationEngine.kt:RecommendationResult]`, `[RecommendationEngine.kt:RecommendationEngine]` — Weighted 100-point scorer and sorter (`recommend`).
- `[OnlineMovieDiscoveryEngine.kt:OnlineDiscoveryOutcome]`, `[OnlineMovieDiscoveryEngine.kt:OnlineMovieDiscoveryEngine]` — Live TMDB discovery/search orchestrator (`discover`) handling similarity, title/person disambiguation, multi-actor queries, keyword ID resolution, and country exclusions.

## Invariants
- `[QueryParser.kt:QueryParser]` — Contradictory date ranges (e.g., `"after 2020 before 2015"`) flag `isContradictoryDateRange = true` and skip residual person lookup; positive genre IDs are always subtracted from `excludedGenreIds` in `QueryFilterBuilder.build`; `SimilarityDetector` refuses to treat genre names as literal movie titles and emits a `clarificationPrompt` for overly broad titles (e.g., `"the"`).
- `[ConversationContext.kt:ConversationContextManager]` — Any intent in `{DISCOVER, REFINE_FILTER, CHANGE_COUNTRY, CHANGE_GENRE, CHANGE_SORT, REMOVE_FILTER, RESET}` resets `currentPage` to `1` and clears `shownMovieIds`; `LOAD_MORE` increments `currentPage` while preserving `activeFilters`.
- `[MovieSearchEngine.kt:MovieSearchEngine]` — `buildLibraryFromSnapshot` ignores TV items (`item.isTv`); `matchesAllFilters` enforces every active filter conjunctively and `matchesCountryMetadata` matches only stored `originCountryCodes` / `productionCountryNames`, never `originalLanguage`.
- `[RecommendationEngine.kt:RecommendationEngine]` — Total score is clamped to `[0.0, 100.0]` (30 genre + 25 country + 20 keyword/mood + 10 year + 10 rating + 5 popularity) and `matchReasons` is capped at 3 distinct entries.
- `[OnlineMovieDiscoveryEngine.kt:OnlineMovieDiscoveryEngine]` — Retries at most once (`250L` ms delay) on `IOException` while propagating `CancellationException`; omits items without `posterPath`; when `excludedCountryIsos` is non-empty, enriches up to 60 base records via parallel `getMovieDetails` calls before filtering out excluded origin/production countries.

## Side Effects
- `[OnlineMovieDiscoveryEngine.kt:OnlineMovieDiscoveryEngine]` — Issues live HTTP requests to TMDB via `TmdbApiService` (`searchMovies`, `searchPeople`, `searchKeywords`, `getMovieDetails`, `discoverMoviesAssistant`) and caches person and keyword ID lookups in memory (`personCache`, `keywordIdCache`).
- `[ConversationContext.kt:ConversationContextManager]` — Mutates in-memory session filter state, page counter, and `shownMovieIds`.

## Verification
- Run: `./gradlew testDebugUnitTest`
