# details

## Overview
Jetpack Compose screen implementations for media and cast detail views in `com.oam.zenithmovies.ui.screens.details`. This package renders TMDB movie details, TMDB TV show season/episode details, external catalog provider details, and full cast listings, integrating inline portrait/fullscreen playback, trailer launching, multi-provider stream resolution/pre-warming, and download modal handoff.

## Interface
- `[CastScreen.kt:CastScreen]` — `@Composable` screen displaying a ranked, scrollable cast list for a given title with a liquid-glass back bar.
- `[MovieDetailsScreen.kt:MovieDetailsScreen]` — `@Composable` screen fetching TMDB movie details, similar titles, watch progress, and multi-provider streams; hosts inline playback via `InlinePlayerDetailsScaffold` and download initiation via `DownloadDialog`.
- `[MovieDetailsScreen.kt:StylishHeroTitle]` — `internal @Composable` stylized uppercase hero title with accent-highlighted numeric/Roman suffix.
- `[MovieDetailsScreen.kt:MetadataBadge]` — `internal @Composable` compact badge chip for certifications, quality, audio tags, and release status.
- `[MovieDetailsScreen.kt:CreditInfoRow]` — `internal @Composable` two-column label/value row for director, writer, star, producer, creator, and studio credits.
- `[MovieDetailsScreen.kt:CastCircularAvatarCard]` — `internal @Composable` circular avatar card for horizontal cast carousels.
- `[MovieDetailsScreen.kt:formatMovieRuntime]` — `internal` helper formatting runtime minutes as `"Xh Ym"` or `"Ym"` (defaulting to `"2h 10m"` when null or non-positive).
- `[ProviderDetailsScreen.kt:ProviderDetailsScreen]` — `@Composable` screen displaying metadata, feeds/seasons, episodes, direct stream links, inline playback, and downloads for a specific `providerId` and `postLink`.
- `[TvShowDetailsScreen.kt:TvShowDetailsScreen]` — `@Composable` screen fetching TMDB TV details, season episode lists, watch progress, and per-episode multi-provider streams with inline playback and `DownloadDialog` integration.
- Subdirectories: None

## Invariants
- `[MovieDetailsScreen.kt:MovieDetailsScreen]`, `[TvShowDetailsScreen.kt:TvShowDetailsScreen]`: Only streams with `url` starting with `"http"` (case-insensitive) are retained in `availableReleases`, deduplicated by `url` and sorted via `MultiProviderResolver.sortStreams` using `"Hindi"` when `originalLanguage` equals `"hi"` (otherwise `"English"`).
- `[MovieDetailsScreen.kt:MovieDetailsScreen]`, `[TvShowDetailsScreen.kt:TvShowDetailsScreen]`: Pre-warming via `StreamFastArbiter.preWarmCandidates` (`maxProbes = 4`) is skipped when `performanceModeEnabled` is true or `isEarlyProduction` is true; `More Like This` lists exclude the active item ID and are capped at 20 items.
- `[MovieDetailsScreen.kt:MovieDetailsScreen]`, `[TvShowDetailsScreen.kt:TvShowDetailsScreen]`: Resume/Start Over controls appear only when saved `WatchProgressItem.lastPositionMs > 5_000L`, and unreleased titles/episodes block playback with a toast notice unless `hasPlayableStreams` is true.
- `[TvShowDetailsScreen.kt:TvShowDetailsScreen]`: `availableSeasons` prefers seasons with `seasonNumber > 0` (falling back to all seasons or a synthetic Season 1 with `episodeCount = 10`); `inlinePlayerSpec` stays synchronized with `availableSeasons` and `seasonEpisodesMap`, and empty TMDB episode lists fall back to numeric `1..fallbackCount` chips.
- `[ProviderDetailsScreen.kt:ProviderDetailsScreen]`: Live provider metadata loading waits at most `1_500L` ms via `withTimeoutOrNull` before rendering `VegaProviderRepository.getTmdbFallbackMeta`, and merges eventual live metadata while preserving non-blank fallback artwork; background pre-warming (`maxProbes = 3`) is skipped in performance mode or when `StreamCacheManager.getProviderStreams` already holds streams.
- `[ProviderDetailsScreen.kt:ProviderDetailsScreen]`: `launchPlayback` requires a non-blank `streamLink` and locks `InlinePlayerSpec.lockedProviderId` to `providerId`.
- `[CastScreen.kt:CastScreen]`: `LazyColumn` items are keyed by `"${item.id}_$idx"` and display 1-based `#rank` badges matching list order.

## Side Effects
- `[MovieDetailsScreen.kt:MovieDetailsScreen]`, `[TvShowDetailsScreen.kt:TvShowDetailsScreen]`: Network reads via `MovieRepository` (TMDB details, season episodes, similar/genre/popular fallbacks, smart similar seeds), stream scraping via `MultiProviderResolver.resolveAllStreams`, and candidate probing via `StreamFastArbiter.preWarmCandidates` on `Dispatchers.IO`.
- `[ProviderDetailsScreen.kt:ProviderDetailsScreen]`: Network/cache reads via `VegaProviderRepository`, `TmdbApiService`, and `StreamCacheManager`, plus `StreamFastArbiter.preWarmCandidates` probing on `Dispatchers.IO`.
- `[MovieDetailsScreen.kt:MovieDetailsScreen]`, `[TvShowDetailsScreen.kt:TvShowDetailsScreen]`, `[ProviderDetailsScreen.kt:ProviderDetailsScreen]`: Writes interaction weights to `OnDeviceRecommendationEngine`, persists server choice via `PlaybackServerPreferenceManager.savePreferredServer`, launches `PlayerActivity.launchTrailer`, opens `DownloadDialog`, triggers `ZenithHaptics`, and displays `ZenithToastManager` messages.
- `[CastScreen.kt:CastScreen]`: Loads remote cast profile images via Coil (`AsyncImage`) and triggers `ZenithHaptics.tick` on back navigation.

## Verification
- Run: `./gradlew testDebugUnitTest`
