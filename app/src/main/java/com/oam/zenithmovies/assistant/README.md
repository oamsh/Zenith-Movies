# Assistant (`com.oam.zenithmovies.assistant`)

## Overview
Conversational movie discovery subsystem implementing Zenith Assistant across a three-layer architecture: offline phrase/typo dictionaries (`data`), rule-based NLP query parsing, session context, local/live TMDB search & ranking (`domain`), and reactive Jetpack Compose chat UI (`presentation`). Operates deterministically without external LLM APIs.

## Subdirectories & Boundaries
- **data**: [./data/README.md](./data/README.md) - Offline country, TMDB genre, thematic keyword, and mood dictionaries with bounded Damerau-Levenshtein fuzzy matching.
- **domain**: [./domain/README.md](./domain/README.md) - Rule-based `QueryParser`, multi-turn `ConversationContextManager`, offline `MovieSearchEngine` / `RecommendationEngine`, and real-time TMDB `OnlineMovieDiscoveryEngine`.
- **presentation**: [./presentation/README.md](./presentation/README.md) - `AssistantViewModel`, `AssistantUiState`, `AssistantScreen`, and liquid-glass Compose chat and movie recommendation card components.
