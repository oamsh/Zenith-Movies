# Settings UI (`com.oam.zenithmovies.ui.screens.settings`)

## Overview
Implements the Jetpack Compose settings hub and configuration sub-pages for Zenith Movies in [SettingsScreen.kt](file:///C:/Users/OamLocalUser/Documents/ZenithMovies/app/src/main/java/com/oam/zenithmovies/ui/screens/settings/SettingsScreen.kt). It presents an 8-category hub (`APPEARANCE`, `HAPTICS`, `STREAMING`, `NETWORK`, `DOWNLOADS`, `BACKUP`, `UPDATES`, `ABOUT`) with live status summaries, animates into category detail views via `AnimatedContent`, and hosts liquid-glass configuration modals backed by `LiquidGlassModalOverlay` and `rememberLayerBackdrop`.

## Interface
- `[SettingsScreen.kt:SettingsScreen]` (`@Composable fun SettingsScreen()`): Root composable rendering the 8-category settings hub, category sub-pages, SAF backup/restore launchers, and settings modals (DNS over HTTPS, streaming source mode, catalog provider, content region, excluded qualities, stream provider priority/health, player seekbar style, and app accent/Material You picker).
- `[SettingsScreen.kt:RestartAppDialog]` (`@Composable fun RestartAppDialog(backdrop: LayerBackdrop? = null, restoreResult: BackupRestoreResult? = null, onDismiss: () -> Unit, onRestartConfirmed: () -> Unit)`): Liquid-glass confirmation modal shown after a local `.json` backup restore, displaying restored item counts and triggering app restart on confirmation.
- Subdirectories: None.

## Invariants
- `[SettingsScreen.kt:SettingsScreen]`: `BackHandler(enabled = selectedCategory != null)` intercepts system back presses only on category sub-pages, returning to the settings hub (`selectedCategory = null`).
- `[SettingsScreen.kt:SettingsScreen]`: When single-provider catalog mode is active (`selectedCatalogProviderId != CatalogProviderManager.ALL_DEFAULT`), `Streaming Source Mode`, `Content Region`, and `Stream Providers & Priority` are disabled, and `LaunchedEffect(isSingleProviderMode)` immediately closes `showRegionDialog`, `showProviderPrefsDialog`, and `showStreamingSourceModeDialog`.
- `[SettingsScreen.kt:SettingsScreen]`: `Content Region` is disabled when `isSingleProviderMode || streamingSourceMode == StreamingSourceMode.OTT_MIRRORS`; `Stream Providers & Priority` is enabled only when `!isSingleProviderMode && streamingSourceMode == StreamingSourceMode.MULTI_CLOUD`; `Auto-Fallback to OTT Mirrors` is shown only when `!isSingleProviderMode && streamingSourceMode == StreamingSourceMode.MULTI_CLOUD`.
- `[SettingsScreen.kt:SettingsScreen]`: `selectedQuality` (default `"Auto (Adaptive)"`) and `selectedSubtitleLang` (default `"English"`) are local `remember` UI state that cycle through fixed option lists without persisting to a repository preference manager.
- `[SettingsScreen.kt:SettingsScreen]`: The `Automated Cloudflare / WAF Solver` switch is always `checked = true` and cannot be disabled from the UI.
- `[SettingsScreen.kt:SettingsScreen]`: When `appearanceConfig.performanceModeEnabled` (`zenithColors.performanceMode`) is `true`, the Blur & Glass Studio, Scroll Animation Style selector, and infinite icon/heart-pulse animations (`AnimatedSettingsCategoryIcon`) are suppressed.
- `[SettingsScreen.kt:StreamProvidersPreferenceDialog]`: At least one stream provider must remain enabled (`serverPrefMgr.setProviderEnabled` rejects disabling the final provider), and provider ordering is normalized through `StreamPreferencePolicy.sanitizeProviderOrder`.
- `[SettingsScreen.kt:AppAccentSelectionDialog]`: Custom accent values are clamped to saturation `0.08f..1f` and brightness `0.35f..1f`, hex input is restricted to 6 uppercase hex characters, and colors are sanitized via `MaterialYouAccentResolver.sanitizeCustomAccentForUi` / `sanitizeCustomAccentForDarkUi`.
- `[SettingsScreen.kt:SettingsScreen]`: Both hub (`hubListState`) and sub-page (`subListState`) `LazyColumn` layouts append `floatingBottomBarClearance()` bottom spacing to clear the floating bottom bar.

## Side Effects
- `[SettingsScreen.kt:SettingsScreen]`: Mutates persisted settings across `AppearancePreferencesManager`, `AmbientBackdropPreferenceManager`, `HapticPreferencesManager`, `PlaybackServerPreferenceManager`, `OtaUpdateManager`, `ContentRegionManager`, `CatalogProviderManager`, and `AntiCensorshipDns.saveDnsProvider`.
- `[SettingsScreen.kt:SettingsScreen]`: Reads and writes local backup `.json` files via Android Storage Access Framework (`ActivityResultContracts.CreateDocument`, `ActivityResultContracts.OpenDocument`) on `Dispatchers.IO` through `UserDataSyncManager.exportToUri` and `UserDataSyncManager.importFromUri`, and can restart the process via `UserDataSyncManager.restartApp`.
- `[SettingsScreen.kt:SettingsScreen]`: Computes and clears app caches on `Dispatchers.IO` via `CacheMaintenanceManager.computeAppCacheSizeBytes` / `clearAllCaches`, and invalidates stream/catalog caches via `StreamCacheManager.clear` and `FeedCacheManager.clearRegionCatalogCaches`.
- `[SettingsScreen.kt:SettingsScreen]`: Triggers network requests via `OtaUpdateManager.checkForUpdates`, `RemoteConfigManager.fetchAndApply`, and `OttMirrorStreamResolver.preWarmSessionIfNeeded` (on `Dispatchers.IO`).
- `[SettingsScreen.kt:DnsSelectionDialog]`: Probes all `AntiCensorshipDns.DnsProvider.entries` over the network using `AntiCensorshipDns.measureAllProvidersSpeed`.
- `[SettingsScreen.kt:StreamProvidersPreferenceDialog]`: Syncs remote providers via `RemoteProviderSyncManager.syncProviders(force = true)` and runs live health checks via `ProviderHealthInspector.inspectAllProviders`.
- `[SettingsScreen.kt:SettingsScreen]`: Emits tactile feedback via `ZenithHaptics` and displays toast messages via `ZenithToastManager.show`.

## Verification
- Run: `./gradlew testDebugUnitTest`
