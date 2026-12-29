# ui/common

## Overview
Shared Jetpack Compose UI components, modifiers, modal overlays, and presentation utilities for ZenithMovies (`com.oam.zenithmovies.ui.common`). This package provides iOS-inspired Liquid Glass surfaces, adaptive poster ambient backdrops and color extraction, TMDB title logo rendering with metallic emblem fallbacks, reusable poster cards and long-press quick menus, GPU-layer scroll animation math/modifiers, shimmer skeleton placeholders, provider-scoped catalog browsing, global toast coordination, and modal hosts for OTA updates, WAF solving, and streaming diagnostics.

## Interface
- **Ambient Poster Backdrops & Slideshow (`AmbientPosterBackdrop.kt`)**:
  - `[AmbientPosterBackdrop.kt:AmbientPaletteColors]`: Data class holding `primaryRgb: Int` and `secondaryRgb: Int`.
  - `[AmbientPosterBackdrop.kt:PosterPaletteExtractor]`: Object providing quantized HSV palette extraction (`extractAmbientPaletteFromRgb`) and thread-safe LRU caching (`DEFAULT_PALETTE`, `getCached`, `putCached`, `clearCache`).
  - `[AmbientPosterBackdrop.kt:rememberPosterAmbientPalette]`: Composable extracting/caching `AmbientPaletteColors` from `imageUrl` when `enabled` is true.
  - `[AmbientPosterBackdrop.kt:heroAmbientEdgeFade]`: `Modifier` extension fading the bottom edge of a hero poster using `BlendMode.DstIn`.
  - `[AmbientPosterBackdrop.kt:HeroBottomAmbientScrim]`: Composable drawing the hero readability gradient scrim (`ambientEnabled`, `containedCardScrim`).
  - `[AmbientPosterBackdrop.kt:AmbientPosterBackdropLayer]`: Composable rendering the background, inverted blurred poster reflection, and multi-tone radial accent glow driven by `AmbientBackdropConfig` and `scrollOffsetPx`.
  - `[AmbientPosterBackdrop.kt:AmbientPosterBackdropContainer]`: Composable capturing `AmbientPosterBackdropLayer` into a `LayerBackdrop` passed to `content`.
  - `[AmbientPosterBackdrop.kt:DetailsPosterSlideshow]`: Composable cycling `posterUrls` every `intervalMs` with `onActivePosterChanged` callback and scroll-linked fade/zoom/blur.
- **Liquid Glass Primitives (`LiquidGlassComponents.kt`)**:
  - `[LiquidGlassComponents.kt:liquidGlassSurface]`: `Modifier` extension applying backdrop blur, AGSL lens refraction/chromatic dispersion (`API 33+`), highlights, shadows, or matte/performance-mode fallbacks.
  - `[LiquidGlassComponents.kt:LiquidGlassIconButton]`: Interactive circular glass icon button (`onClick`).
  - `[LiquidGlassComponents.kt:LiquidGlassCircleBadge]`: Non-interactive circular glass icon badge.
  - `[LiquidGlassComponents.kt:LiquidGlassPillButton]`: Interactive capsule glass button (`isPrimaryGlass`, `onClick`, `content`).
  - `[LiquidGlassComponents.kt:LiquidGlassSearchField]`: Glass search input capsule (`query`, `onQueryChange`, `placeholder`).
  - `[LiquidGlassComponents.kt:LiquidGlassFilterChipBar]`: Horizontal scrollable chip dock with an animated sliding glass droplet indicator (`labels`, `selectedIndex`, `onSelected`).
  - `[LiquidGlassComponents.kt:LiquidGlassDarkCanvas]`: Background container providing a `LayerBackdrop` to child glass components.
  - `[LiquidGlassComponents.kt:LiquidGlassModalOverlay]`: Full-screen animated modal scrim and card (or `Dialog` fallback when `backdrop == null`) providing a separate `innerBackdrop` and `onDismiss` callback.
  - `[LiquidGlassComponents.kt:LiquidGlassCardItem]`: Selectable glass card/chip container (`isSelected`, optional `onClick`).
  - `[LiquidGlassComponents.kt:WatchTrailerPillButton]`: Full-width trailer action pill with YouTube icon (`label`, `onClick`).
  - `[LiquidGlassComponents.kt:ScreenHeaderPill]`: Floating capsule header pill (`title`, `icon`, optional `backdrop`).
- **Movie Logo & Title (`MovieLogoTitle.kt`)**:
  - `[MovieLogoTitle.kt:OfficialMovieLogoTitle]`: Composable rendering TMDB transparent title logos via Coil with automatic dark-logo brightening, falling back to a theatrical metallic/accent emblem when `logoUrl` is missing or fails to load.
- **Poster Cards (`MoviePosterCard.kt`)**:
  - `[MoviePosterCard.kt:MoviePosterCard]`: Poster card for `MovieDto` (`isTop10`, `cardWidth`, `onClick`, `onLongClick`).
  - `[MoviePosterCard.kt:TvPosterCard]`: Poster card for `TvDto` (`isTop10`, `cardWidth`, `onClick`, `onLongClick`).
  - `[MoviePosterCard.kt:HomeMediaPosterCard]`: Poster card for mixed `HomeMediaItem` (`isTop10`, `cardWidth`, `onClick`, `onLongClick`).
  - `[MoviePosterCard.kt:VegaPostCard]`: Poster card for `VegaPost` (`isTop10`, `cardWidth`, `onClick`, `onLongClick`).
- **Long-Press Poster Quick Menu (`PosterQuickMenu.kt`)**:
  - `[PosterQuickMenu.kt:PosterQuickMenuTarget]`: Target payload data class with `isContinueWatching` property and `companion object` factories (`fromMovie`, `fromTvShow`, `fromHomeMedia`, `fromVegaPost`, `fromWatchProgress`).
  - `[PosterQuickMenu.kt:PosterQuickMenuHost]`: Self-contained host managing `PosterQuickMenuOverlay`, immediate playback, stream resolution + `DownloadDialog`, details navigation (`onViewDetails`), and Continue Watching removal (`onRemoveFromContinueWatching`).
  - `[PosterQuickMenu.kt:PosterQuickMenuOverlay]`: Blurred modal overlay (or `Dialog` fallback) spotlighting the poster above action rows (`onDismiss`, `onPlayImmediately`, `onDownload`, `onViewDetails`, `onRemoveFromContinueWatching`).
- **Scroll Animations (`ScrollAnimationModifiers.kt`)**:
  - `[ScrollAnimationModifiers.kt:DetailsPosterScrollValues]`: Data class for hero poster `alpha`, `scale`, `translationY`, and `blurRadiusPx`.
  - `[ScrollAnimationModifiers.kt:ScrollTransformValues]`: Data class for card/item `scale`, `alpha`, `translationX`, `translationY`, `rotationX`, `rotationY`, and `rotationZ`.
  - `[ScrollAnimationModifiers.kt:ScrollAnimationMath]`: Pure math object exposing `computeHorizontalTransform`, `computeVerticalTransform`, and `computeDetailsPosterTransform`.
  - `[ScrollAnimationModifiers.kt:EffectiveScrollAnimationConfig]`: Data class pairing `enabled: Boolean` and `style: ScrollAnimationStyle`.
  - `[ScrollAnimationModifiers.kt:rememberEffectiveScrollAnimationConfig]`: Composable observing `AppearancePreferencesManager` and `PerformanceModePolicy`.
  - `[ScrollAnimationModifiers.kt:rememberScrollMotionState]`: Composable animating scroll motion strength (`0f..1f`) from `isScrollInProgress`.
  - `[ScrollAnimationModifiers.kt:animatedHorizontalCard]`, `[ScrollAnimationModifiers.kt:animatedVerticalItem]`, `[ScrollAnimationModifiers.kt:animatedGridCard]`, `[ScrollAnimationModifiers.kt:detailsPosterScrollEffect]`: `Modifier` extensions executing inside `graphicsLayer`.
- **Skeleton Placeholders (`SkeletonLoading.kt`)**:
  - `[SkeletonLoading.kt:shimmerEffect]`: Composable `Modifier` extension rendering an animated gradient shimmer or flat base color in performance mode.
  - `[SkeletonLoading.kt:HomeScreenSkeleton]`: Full-screen loading skeleton for the Home feed.
  - `[SkeletonLoading.kt:DetailsScreenSkeleton]`: Full-screen loading skeleton for movie/TV details.
  - `[SkeletonLoading.kt:GridPageSkeleton]`: 3-column loading grid skeleton (`showSearchBar`).
- **Provider Catalog Browsing (`VegaProviderBrowseContent.kt`)**:
  - `[VegaProviderBrowseContent.kt:VegaProviderBrowseContent]`: Composable rendering provider-scoped section chips, 3-column `VegaPostCard` grid, pagination, search bar, and `PosterQuickMenuHost` (`providerId`, `screenTitle`, `preferTvSections`, `onPostClick`).
- **Dialogs & Global Toasts**:
  - `[OtaUpdateDialog.kt:OtaUpdateModalHost]`: Global OTA modal host observing `OtaUpdateManager.uiState` (`backdrop`, `accentColor`, `showUpToDateModal`, `onDismissUpToDateModal`).
  - `[StreamingDiagnosticsDialog.kt:StreamingDiagnosticsDialog]`: Modal dialog inspecting and exporting `StreamingDiagnostics` telemetry (`backdrop`, `onDismiss`).
  - `[WafSolverDialog.kt:WafSolverDialog]`: WebView-based interactive Cloudflare/WAF challenge dialog observing `WafResolver.activeChallenge`.
  - `[ZenithToastManager.kt:ZenithToastManager]`: Global toast coordinator object (`ToastMessage`, `currentToast: StateFlow<ToastMessage?>`, `init`, `registerHost`, `unregisterHost`, `show`, `dismiss`).
  - `[ZenithToastManager.kt:LiquidGlassToastHost]`: Composable overlay hosting `ZenithToastManager.currentToast` in a Liquid Glass pill (`backdrop`, `bottomPadding`).
- Subdirectories: None (leaf package).

## Invariants
- **Theme & Performance Mode Gating**:
  - `[LiquidGlassComponents.kt:liquidGlassSurface]`, `[AmbientPosterBackdrop.kt:AmbientPosterBackdropLayer]`, `[AmbientPosterBackdrop.kt:DetailsPosterSlideshow]`, `[SkeletonLoading.kt:shimmerEffect]`, `[ScrollAnimationModifiers.kt:rememberEffectiveScrollAnimationConfig]`, and `[ScrollAnimationModifiers.kt:detailsPosterScrollEffect]` must disable expensive GPU shaders, infinite shimmer animations, and runtime blurs (`RenderEffect` / `Modifier.blur`) when `performanceMode` is enabled or on Android versions below API 31 (`Build.VERSION_CODES.S`) / API 33 (`Build.VERSION_CODES.TIRAMISU`) as guarded.
- **Backdrop Layer Separation (No Self-Capture Cycles)**:
  - `[LiquidGlassComponents.kt:LiquidGlassModalOverlay]`, `[LiquidGlassComponents.kt:LiquidGlassFilterChipBar]`, `[LiquidGlassComponents.kt:LiquidGlassDarkCanvas]`, and `[PosterQuickMenu.kt:PosterQuickMenuOverlay]` must capture background content into an outer `LayerBackdrop` and pass a separate inner `LayerBackdrop` to child glass controls; when `backdrop == null`, modal overlays fall back to a `Dialog` + `LiquidGlassDarkCanvas`.
- **Zero-Recomposition Scroll Transforms**:
  - `[ScrollAnimationModifiers.kt:animatedHorizontalCard]`, `[ScrollAnimationModifiers.kt:animatedVerticalItem]`, `[ScrollAnimationModifiers.kt:animatedGridCard]`, and `[ScrollAnimationModifiers.kt:detailsPosterScrollEffect]` must read scroll state and apply transforms solely inside `graphicsLayer` rather than during composition.
- **Palette & Badge Consistency**:
  - `[AmbientPosterBackdrop.kt:PosterPaletteExtractor]` keeps an LRU cache bounded to `120` entries, ignores pixels with `alpha < 128`, `v < 0.12f`, or near-white highlights (`v > 0.94f && s < 0.14f`), and guarantees a valid `AmbientPaletteColors` fallback (`DEFAULT_PALETTE` or cool slate for monochrome).
  - `[MoviePosterCard.kt:MoviePosterCard]` / `[MoviePosterCard.kt:TvPosterCard]` / `[MoviePosterCard.kt:HomeMediaPosterCard]` / `[MoviePosterCard.kt:VegaPostCard]` render `TOP 10` exclusively over the star rating badge when `isTop10 == true`, and `[MoviePosterCard.kt:VegaPostCard]` substitutes `"Loading title..."` when `post.title` is blank or matches `post.durationText`.
- **Strict Provider-Only Browsing & Mandatory OTA Enforcement**:
  - `[VegaProviderBrowseContent.kt:VegaProviderBrowseContent]` performs search exclusively against the active provider (or `OttMirrorClient` for `OTT_COMBINED`) with a minimum trimmed query length of 2 characters and zero TMDB search fallback.
  - `[OtaUpdateDialog.kt:OtaUpdateModalHost]` suppresses dismiss/later/cancel/close controls whenever `isMandatory` is true.
- **WAF Challenge Settlement**:
  - `[WafSolverDialog.kt:WafSolverDialog]` must not auto-resolve while Cloudflare challenge markers (`"just a moment"`, `"attention required"`, `"challenge-form"`, `"cf-challenge-running"`) are present in the DOM or before `userver.*` verification hosts have settled for at least `900ms` (unless manually forced via `"Done & Continue"`).

## Side Effects
- **Network & Image Loading**:
  - `[AmbientPosterBackdrop.kt:rememberPosterAmbientPalette]` executes `Coil.imageLoader(context).execute(...)` on `Dispatchers.IO` (`allowHardware(false)`) and writes extracted palettes to `[AmbientPosterBackdrop.kt:PosterPaletteExtractor]`'s synchronized in-memory LRU cache.
  - `[AmbientPosterBackdrop.kt:DetailsPosterSlideshow]` preloads upcoming slideshow URLs via `context.imageLoader.enqueue(...)`.
  - `[MovieLogoTitle.kt:OfficialMovieLogoTitle]` loads logo bitmaps with `allowHardware(false)` and reads pixel luminance on `onSuccess`.
  - `[PosterQuickMenu.kt:PosterQuickMenuHost]` resolves stream metadata/episodes/links via `VegaProviderRepository` or `MultiProviderResolver.resolveAllStreams(..., allowWafPrompt = false)` on `Dispatchers.IO`, reads/writes `StreamCacheManager`, launches `PlayerActivity`, and mutates `WatchProgressRepository` on item removal.
  - `[VegaProviderBrowseContent.kt:VegaProviderBrowseContent]` fetches catalogs, pages, searches, and OTT artwork enrichment from `OttMirrorClient` / `VegaProviderRepository` and caches tab/scroll state in process-wide `VegaBrowseSessionCache` (`ConcurrentHashMap`).
- **System Intents, File Export & WebView**:
  - `[OtaUpdateDialog.kt:OtaUpdateModalHost]` triggers `OtaUpdateManager` downloads/cancellations/state resets and launches Android system package-install and unknown-sources settings activities.
  - `[StreamingDiagnosticsDialog.kt:StreamingDiagnosticsDialog]` mutates `StreamingDiagnostics` settings/logs (`setEnabled`, `setScenarioTag`, `setManualVpnStatus`, `clearAll`), writes JSON/CSV exports via `ContentResolver.openOutputStream` on `Dispatchers.IO`, and shares cache files via `FileProvider` + `Intent.ACTION_SEND`.
  - `[WafSolverDialog.kt:WafSolverDialog]` instantiates/destroys an Android `WebView` with JS/DOM storage enabled, polls and flushes `CookieManager` / `CookieSyncManager`, persists WAF cookies via `CookieSyncManager.storeWafCookies`, and resolves/cancels `WafResolver` challenges.
- **Preferences, Haptics & Toasts**:
  - `[ScrollAnimationModifiers.kt:rememberEffectiveScrollAnimationConfig]` reads `AppearancePreferencesManager` preferences flow.
  - `[MoviePosterCard.kt:MoviePosterCard]` (and sibling cards), `[LiquidGlassComponents.kt:LiquidGlassSearchField]`, `[LiquidGlassComponents.kt:LiquidGlassFilterChipBar]`, `[PosterQuickMenu.kt:PosterQuickMenuOverlay]`, and `[WafSolverDialog.kt:WafSolverDialog]` trigger `ZenithHaptics` feedback.
  - `[ZenithToastManager.kt:ZenithToastManager]` and `[ZenithToastManager.kt:LiquidGlassToastHost]` maintain `activeHosts` count and `currentToast` `StateFlow`, falling back to `android.widget.Toast` on the main `Looper` when no UI host is registered.

## Verification
- Run: `./gradlew testDebugUnitTest`
