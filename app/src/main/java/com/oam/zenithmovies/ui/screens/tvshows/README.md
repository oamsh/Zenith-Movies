# TV Shows Screen

## Overview
Implements the TV Shows browse and search tab with genre filter chips, personalized "For You" on-device recommendations, persisted scroll/filter state, and TMDB/Vega catalog provider switching.

## Interface
- `[TvShowsScreen.kt:TvShowsScreenStateHolder]`: Singleton state holder persisting `selectedGenreIndex`, `currentPage`, `maxKnownPage`, `tvList`, `searchResults`, `searchQuery`, `scrollIndex`, `scrollOffset`, `isLoaded`, `loadedRegion`, and `resetForRegionChange(newRegion: String)`.
- `[TvShowsScreen.kt:TvShowsScreen]`: `@Composable` screen displaying either `VegaProviderBrowseContent` (for non-default catalog providers) or a 3-column TV show grid with floating liquid glass header, search bar, genre chips, `PaginationBar`, and `PosterQuickMenuHost`.

## Invariants
- `[TvShowsScreen.kt:TvShowsScreen]` delegates to `VegaProviderBrowseContent(..., preferTvSections = true)` whenever `CatalogProviderManager.effectiveCatalogProviderIdFlow` is not `CatalogProviderManager.ALL_DEFAULT`.
- `[TvShowsScreen.kt:TvShowsScreen]` resets `[TvShowsScreen.kt:TvShowsScreenStateHolder]` via `resetForRegionChange` whenever `ContentRegionManager.effectiveRegionFlow` differs from `loadedRegion`.
- `[TvShowsScreen.kt:TvShowsScreen]` handles the `"For You"` genre (`id == -3`) by fetching trending (`-1`) and popular (`-2`) TV pages, deduplicating by `id`, ranking via `OnDeviceRecommendationEngine.buildRecommendations(..., limit = 30)`, filtering `it.item.isTv`, and mapping items back to `TvDto`.
- `[TvShowsScreen.kt:TvShowsScreen]` executes `repository.searchTv` only when `query.length >= 3` (clearing `searchResults` otherwise), hides genre chips and `PaginationBar` while `searchQuery` is non-blank, and sets `isTop10 = true` only when `selectedGenreIndex == 1`, `index < 10`, and `searchQuery.isBlank()`.

## Side Effects
- `[TvShowsScreen.kt:TvShowsScreen]` mutates `[TvShowsScreen.kt:TvShowsScreenStateHolder]` continuously during scroll and on genre/page/region changes, performs network requests via `MovieRepository.getTvPaged(..., pageSize = 30)` and `MovieRepository.searchTv`, triggers `OnDeviceRecommendationEngine.getInstance(context).enrichMissingSignalsInBackground(repository)` when loading `"For You"`, and displays toasts via `ZenithToastManager.show` on pagination boundary or failure.

## Verification
- Run: `./gradlew testDebugUnitTest`
