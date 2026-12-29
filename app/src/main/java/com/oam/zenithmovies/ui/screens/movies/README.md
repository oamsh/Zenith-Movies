# Movies Screen

## Overview
Implements the Movies browse and search tab with genre filter chips, persisted scroll/filter state, TMDB/Vega catalog provider switching, an Assistant shortcut pill, and the shared `PaginationBar` component used across paginated screens.

## Interface
- `[MoviesScreen.kt:MoviesScreenStateHolder]`: Singleton state holder persisting `selectedGenreIndex`, `currentPage`, `maxKnownPage`, `moviesList`, `searchResults`, `searchQuery`, `scrollIndex`, `scrollOffset`, `isLoaded`, `loadedRegion`, and `resetForRegionChange(newRegion: String)`.
- `[MoviesScreen.kt:MoviesScreen]`: `@Composable` screen displaying either `VegaProviderBrowseContent` (for non-default catalog providers) or a 3-column movie grid with floating liquid glass header, search bar, genre chips, and `PosterQuickMenuHost`.
- `[MoviesScreen.kt:computePaginationWindow]`: `internal` pure helper computing the visible `IntRange` page window around `currentPage`.
- `[MoviesScreen.kt:PaginationBar]`: Reusable `@Composable` liquid glass pagination bar displaying "Prev", page capsules, and "Next".

## Invariants
- `[MoviesScreen.kt:MoviesScreen]` delegates to `VegaProviderBrowseContent(..., preferTvSections = false)` whenever `CatalogProviderManager.effectiveCatalogProviderIdFlow` is not `CatalogProviderManager.ALL_DEFAULT`.
- `[MoviesScreen.kt:MoviesScreen]` resets `[MoviesScreen.kt:MoviesScreenStateHolder]` via `resetForRegionChange` whenever `ContentRegionManager.effectiveRegionFlow` differs from `loadedRegion`.
- `[MoviesScreen.kt:MoviesScreen]` executes `repository.searchMovies` only when `query.length >= 3` (clearing `searchResults` otherwise), hides genre chips and `PaginationBar` while `searchQuery` is non-blank, and marks `isTop10 = true` only when `selectedGenreIndex == 1`, `index < 10`, and `searchQuery.isBlank()`.
- `[MoviesScreen.kt:computePaginationWindow]` clamps `currentPage` and `windowSize` to `>= 1` and bounds the returned range to `[1, maxPages]` when `maxPages` is provided.
- `[MoviesScreen.kt:PaginationBar]` omits "Prev" when `currentPage <= 1` and omits "Next" when `!hasNextPage` or `currentPage >= maxPages`.

## Side Effects
- `[MoviesScreen.kt:MoviesScreen]` mutates `[MoviesScreen.kt:MoviesScreenStateHolder]` continuously during scroll and on genre/page/region changes, performs network requests via `MovieRepository.getMoviesPaged(..., pageSize = 30)` and `MovieRepository.searchMovies`, shows toast messages via `ZenithToastManager.show` on pagination boundary/error, and invokes `ZenithHaptics.click` on Assistant clicks.
- `[MoviesScreen.kt:PaginationBar]` triggers `ZenithHaptics.click` (Prev/Next) and `ZenithHaptics.tick` (page capsules) on user selection.

## Verification
- Run: `./gradlew testDebugUnitTest`
