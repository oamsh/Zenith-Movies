# Assistant Presentation (`com.oam.zenithmovies.assistant.presentation`)

## Overview
Jetpack Compose UI, state models, and `ViewModel` for Zenith Assistant. Connects user chat turns and removable active filter chips to `QueryParser`, `ConversationContextManager`, and `OnlineMovieDiscoveryEngine`.

## Interface
- `[AssistantState.kt:ChatSender]`, `[AssistantState.kt:AssistantChatMessage]`, `[AssistantState.kt:AssistantUiState]` — UI state models (`DEFAULT_WELCOME_PROMPTS`, `isWelcomeVisible`).
- `[AssistantViewModel.kt:AssistantViewModel]` — `ViewModel` exposing `uiState`, `onInputChanged`, `clearInput`, `submitQuery`, `resetConversation`, and direct chip removal actions (`removeActiveCountryFilter`, `removeActiveGenreFilter`, `removeActiveYearFilter`, `removeActiveKeywordFilter`, `removeActiveSortFilter`, `removeActiveLanguageFilter`, `removeActiveMoodFilter`, `removeActiveSimilarFilter`, `removeActiveTitleFilter`).
- `[AssistantScreen.kt:AssistantScreen]` — Main chat screen composable coordinating header, active filter bar, lazy message list with auto-scroll, typing indicator, and input bar.
- `[AssistantComponents.kt:AssistantHeader]`, `[AssistantComponents.kt:ActiveContextFilterBar]`, `[AssistantComponents.kt:AssistantWelcomeContent]`, `[AssistantComponents.kt:AssistantMessageBubble]`, `[AssistantComponents.kt:AssistantTypingBubble]`, `[AssistantComponents.kt:AssistantInputBar]` — Reusable liquid-glass header, filter chip bar, welcome prompt grid, chat bubbles, and live-preview input bar.
- `[MovieRecommendationCard.kt:MovieRecommendationCard]` — Clickable movie result card displaying Coil-loaded poster, release year, rating, genres, overview snippet, up to 2 match reason badges, and a `"View Details"` action.

## Invariants
- `[AssistantViewModel.kt:AssistantViewModel]` — Debounces live filter badge preview parsing by `180L` ms on `Dispatchers.Default`; cancels pending `previewDebounceJob` and `queryExecutionJob` before launching a new query or filter edit; submitting `"Retry"` (case-insensitive) re-runs `lastSubmittedQuery`; clears `footerActions` from prior messages whenever a new assistant response arrives; resets the conversation automatically if direct filter removal leaves `!updated.hasAnyFilter`.
- `[AssistantScreen.kt:AssistantScreen]` — Exposes semantics `contentDescription = "assistant_state:${uiState.messages.size}:${uiState.isTyping}"` and auto-scrolls to the newest message or typing bubble when `messages.size` or `isTyping` changes.
- `[AssistantComponents.kt:ActiveContextFilterBar]` — Renders only when at least one active filter chip or non-`RELEVANCE` sort is present.

## Side Effects
- `[AssistantViewModel.kt:AssistantViewModel]` — Executes live TMDB network queries on `Dispatchers.IO` via `OnlineMovieDiscoveryEngine.discover`, mutates `ConversationContextManager` and `_uiState`, and logs turn/result diagnostics under tag `"ZenithAssistantEval"`.
- `[AssistantComponents.kt:AssistantHeader]`, `[AssistantComponents.kt:AssistantWelcomeContent]`, `[AssistantComponents.kt:AssistantMessageBubble]`, `[AssistantComponents.kt:AssistantInputBar]`, `[MovieRecommendationCard.kt:MovieRecommendationCard]` — Trigger tactile feedback via `ZenithHaptics.tick` and `ZenithHaptics.click`.
- `[MovieRecommendationCard.kt:MovieRecommendationCard]` — Loads remote poster images via Coil `AsyncImage`.

## Verification
- Run: `./gradlew testDebugUnitTest`
