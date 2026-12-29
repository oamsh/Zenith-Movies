# Main Navigation Shell (`ui.screens.main`)

## Overview
Implements the root navigation shell and floating Liquid Glass bottom navigation bar for ZenithMovies. The package coordinates top-level tab switching, an in-memory detail route stack with predictive/animated transitions and system back handling, scroll-reactive chrome hiding and detent haptics, the Home mode-switch floating pill, and the draggable optical-glass bottom dock.

## Interface
- `[MainScreen.kt:BottomNavTab]`: Public enum (`HOME`, `MOVIES`, `TV_SHOWS`, `DOWNLOADS`, `SETTINGS`) with `title: String` and `icon: ImageVector`.
- `[MainScreen.kt:ScrollReaction]`: `internal data class` (`shouldHideBar: Boolean`, `shouldTriggerHaptic: Boolean`, `hasVerticalMovement: Boolean`) emitted by `[MainScreen.kt:SmartScrollBehaviorTracker]`.
- `[MainScreen.kt:SmartScrollBehaviorTracker]`: `internal class` (`hideThresholdPx: Float`, `hapticStepPx: Float`) with `onScrollConsumed(consumedX, consumedY, isUserInput, isAlreadyHidden): ScrollReaction` and `onScrollStopped()`.
- `[MainScreen.kt:MainScreen]`: Root `@Composable` screen hosting tab screens (`HomeScreen`, `MoviesScreen`, `TvShowsScreen`, `DownloadsScreen`, `SettingsScreen`), detail routes (`CategoryDetailScreen`, `VegaCategoryDetailScreen`, `ProviderDetailsScreen`, `MovieDetailsScreen`, `TvShowDetailsScreen`, `CastScreen`, `AssistantScreen`), `HomeModeSwitchFloatingPill`, and `FloatingGlassBottomBar`.
- `[FloatingGlassBottomBar.kt:floatingBottomBarClearance]`: `@Composable` helper returning `WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 92.dp`.
- `[FloatingGlassBottomBar.kt:FloatingGlassBottomBar]`: `@Composable` floating Liquid Glass bottom navigation bar taking `selectedTab: BottomNavTab`, `backdrop: LayerBackdrop`, `onTabSelected: (BottomNavTab) -> Unit`, `modifier: Modifier = Modifier`, and `tabs: List<BottomNavTab> = BottomNavTab.entries`.
- Subdirectories: None.

## Invariants
- **Tab visibility & back-stack consistency**: `[MainScreen.kt:MainScreen]` excludes `BottomNavTab.DOWNLOADS` when `remoteConfig.features.showDownloadsTab` is false and coerces `selectedTab` to the first visible tab if needed. `BackHandler` is enabled only when `detailStack.isNotEmpty()` to pop the top `DetailRoute`; selecting any tab in `[FloatingGlassBottomBar.kt:FloatingGlassBottomBar]` clears `detailStack`.
- **Chrome visibility rules**: `[MainScreen.kt:MainScreen]` hides `FloatingGlassBottomBar` on `DetailRoute.MovieDetails`, `DetailRoute.TvShowDetails`, `DetailRoute.ProviderDetails`, and `DetailRoute.ZenithAssistant`, or when `appearanceConfig.immersiveStickyScroll && isBottomBarScrollHidden`. `HomeModeSwitchFloatingPill` is visible only on `BottomNavTab.HOME` with an empty `detailStack` when `appearanceConfig.showHomeModeSwitch && !isHomeSwitchScrollHidden && showBottomNavBar`.
- **Scroll thresholds & auto-restore**: `[MainScreen.kt:SmartScrollBehaviorTracker]` requires `abs(consumedY) > 1.2f` and accumulated vertical travel `>= hideThresholdPx` (`24.dp`) before reporting `shouldHideBar`, and ignores programmatic horizontal scroll (`!isUserInput`) for haptic ticks. `[MainScreen.kt:MainScreen]` restores hidden bars on `onPostFling` or after a `140L` ms idle delay.
- **Droplet gesture clamping**: `[FloatingGlassBottomBar.kt:FloatingGlassBottomBar]` clamps `tabCount` to `>= 1`, `selectedIndex` to `>= 0`, `animatedFraction` to `0f..(tabCount - 1).toFloat()`, and `dropletOffsetXPx` to `0f..(totalWidthPx - dropletWidthPx).coerceAtLeast(0f)`, snapping during drag and springing to `selectedIndex.toFloat()` on release.
- **API-level & performance-mode glass fallback**: `[FloatingGlassBottomBar.kt:FloatingGlassBottomBar]` and `[FloatingGlassBottomBar.kt:LiquidGlassDropletOverlay]` gate `Backdrop` lens/vibrancy/highlight effects by `Build.VERSION.SDK_INT` (`TIRAMISU` / API 33+, `S` / API 31+), `zenithColors.liquidGlassEnabled`, and `zenithColors.performanceMode`.

## Side Effects
- **Streaming mode & provider mutations**: Tapping `[MainScreen.kt:HomeModeSwitchFloatingPill]` calls `CatalogProviderManager.selectProvider(CatalogProviderManager.ALL_DEFAULT)`, updates `PlaybackServerPreferenceManager.setStreamingSourceMode(...)` (`MULTI_CLOUD` or `OTT_MIRRORS`), displays a toast via `ZenithToastManager.show`, and launches `OttMirrorStreamResolver.preWarmSessionIfNeeded(context)` on `Dispatchers.IO` when switching to `OTT_MIRRORS`.
- **Haptic feedback**: `[MainScreen.kt:MainScreen]` invokes `ZenithHaptics.scrollTick` on scroll detents, `ZenithHaptics.tick(context, isNav = true)` on back-press pops, and `ZenithHaptics.click` on mode-pill toggles; `[FloatingGlassBottomBar.kt:FloatingGlassBottomBar]` invokes `ZenithHaptics.tick(context, isNav = true)` when dragging across tab slots or selecting a new tab.

## Verification
- Run: `./gradlew testDebugUnitTest`
