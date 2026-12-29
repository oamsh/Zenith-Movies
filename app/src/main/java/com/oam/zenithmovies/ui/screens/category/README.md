# Category Detail Screen

## Overview
Provides full-collection 3-column vertical grid screens for drilling into either TMDB-backed `HomeMediaItem` categories or paginated `VegaPost` provider categories with liquid glass headers and quick-menu support.

## Interface
- `[CategoryDetailScreen.kt:CategoryDetailScreen]`: `@Composable` screen rendering a static `List<HomeMediaItem>` grid with a floating liquid glass back button, top-10 badges for trending collections, and `PosterQuickMenuHost` support.
- `[CategoryDetailScreen.kt:VegaCategoryDetailScreen]`: `@Composable` screen rendering a paginated `VegaPost` grid for a given `providerId` and `filter`, with OTT catalog metadata/artwork enrichment and `PaginationBar` navigation.

## Invariants
- `[CategoryDetailScreen.kt:CategoryDetailScreen]` renders `items` in a 3-column `LazyVerticalGrid` keyed by `item.uniqueKey`, enables `isTop10` only when `title` contains `"Trending"` (case-insensitive) and `index < 10`, and routes clicks via `item.isTv` to `onTvClick(item.id)` or `onMovieClick(item.id)`.
- `[CategoryDetailScreen.kt:VegaCategoryDetailScreen]` scopes pagination and loading state (`currentPage`, `maxKnownPage`, `lastLoadedPage`, `posts`, `isLoading`, `pendingScrollToTop`, `artworkEnrichJob`) to `(providerId, filter)` and shows `PaginationBar` only when `posts.isNotEmpty()` and `(!isOttCatalog || (maxKnownPage ?: 1) > 1)`.
- `[CategoryDetailScreen.kt:VegaCategoryDetailScreen]` restores the previous valid page when a page `> 1` fetch fails or returns empty while `posts` is non-empty, locking `maxKnownPage` on empty responses.
- Both `[CategoryDetailScreen.kt:CategoryDetailScreen]` and `[CategoryDetailScreen.kt:VegaCategoryDetailScreen]` wire separate `layerBackdrop` instances for the liquid glass back button and `PosterQuickMenuHost`.

## Side Effects
- `[CategoryDetailScreen.kt:VegaCategoryDetailScreen]` triggers network/repository calls in `LaunchedEffect(providerId, filter, currentPage)` via `VegaProviderRepository.getPosts`, `OttMirrorClient.getCombinedBrowsePage`, and `OttMirrorClient.resolveMissingPostMetadata`, plus a cancellable coroutine (`artworkEnrichJob`) calling `OttMirrorClient.enrichPostsArtwork(..., maxLookups = 30)`.
- `[CategoryDetailScreen.kt:VegaCategoryDetailScreen]` shows toast notifications via `ZenithToastManager.show` on pagination boundary or failure and scrolls `gridState` to item `0` when `pendingScrollToTop` is set.
- `[CategoryDetailScreen.kt:CategoryDetailScreen]` and `[CategoryDetailScreen.kt:VegaCategoryDetailScreen]` emit navigation haptic feedback via `ZenithHaptics.tick(context, isNav = true)` on back button press.

## Verification
- Run: `./gradlew testDebugUnitTest`
