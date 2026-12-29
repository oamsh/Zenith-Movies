# data\remoteconfig

## Overview
Fetches, validates, caches, and serves declarative remote UI and server configuration (`remote-config.json`). Ensures offline resilience via locally cached validated payloads or built-in defaults without ever executing remote code.

## Interface
- `[RemoteConfigManager.kt:RemoteConfigManager]`: Singleton (`getInstance(context)`) exposing `config: StateFlow<RemoteUiConfig>`, `getLastSyncedAtMs()`, and `suspend fun fetchAndApply(force: Boolean = false): RemoteUiConfig` (plus `internal` test helpers `createForTest`, `setConfigForTest`).
- `[RemoteUiConfig.kt:RemoteUiConfig]`: Strongly typed root remote configuration (`schemaVersion`, `configVersion`, version code bounds, theme accents, `sectionOrder`, `visibleSections`, `categoryTitles`, `uiLabels`, `promoBanner`, `featuredBanners`, `replaceHeroWithRemoteBanners`, `customCategories`, `features`, `servers`), helpers (`isSectionVisible`, `categoryTitle`, `label`, `resolvedAccentColor`, `resolvedSecondaryAccentColor`), and `companion object` defaults (`SECTION_*`, `DEFAULT_SECTION_ORDER`, `DEFAULT_CATEGORY_TITLES`, `DEFAULT_UI_LABELS`, `parseSafeHexColor`).
- `[RemoteUiConfig.kt:RemotePromoBanner]`, `[RemoteUiConfig.kt:RemoteFeaturedBannerOverride]`, `[RemoteUiConfig.kt:RemoteCustomCategoryConfig]`, `[RemoteUiConfig.kt:RemoteFeatureFlags]`, `[RemoteUiConfig.kt:RemoteDefaultServersConfig]`, `[RemoteUiConfig.kt:RemoteOttServersConfig]`, `[RemoteUiConfig.kt:RemoteServersConfig]`: Typed configuration models, including `RemoteFeaturedBannerOverride.toHeroBannerItem()`.
- `[RemoteUiConfig.kt:RemoteConfigParseResult]`: Sealed parse outcome (`Valid`, `Invalid`).
- `[RemoteUiConfig.kt:RemoteUiConfigParser]`: Payload validator and sanitizer exposing `parseAndValidate(rawJson, installedVersionCode)`.
- Subdirectories: None.

## Invariants
- `[RemoteConfigManager.kt:RemoteConfigManager.fetchAndApply]` enforces a 5-minute refresh cooldown (`REFRESH_COOLDOWN_MS`) unless `force = true`, serializes fetches with `fetchMutex`, and ignores non-HTTPS URLs checked via `UpdateManifestParser.isValidHttpsUrl`.
- `[RemoteUiConfig.kt:RemoteUiConfigParser.parseAndValidate]` rejects blank payloads or payloads larger than 256 KB (`MAX_JSON_CHARS`), requires `schemaVersion == 1`, and rejects configs outside `[minAppVersionCode, maxAppVersionCode]` for `installedVersionCode`.
- `[RemoteUiConfig.kt:RemoteUiConfigParser.parseAndValidate]` falls back to default hex accents if colors do not match `#RRGGBB` or `#AARRGGBB`, caps label/title/banner string lengths, drops featured banners without positive `id`/non-blank `title`/valid HTTPS `backdropUrl`, validates hostnames (`HOST_REGEX`), rejects CR/LF in `userAgent`, and requires `extNameCookie` to start with `ext_name=` without `;`.
- Invalid remote or cached payloads never replace a valid active configuration (`_config`).

## Side Effects
- `[RemoteConfigManager.kt:RemoteConfigManager]` reads and writes `SharedPreferences` (`zenith_remote_config_prefs`) for raw cached JSON and last sync timestamp.
- `[RemoteConfigManager.kt:RemoteConfigManager.fetchAndApply]` executes HTTPS GET requests (up to 2 attempts in `fetchJsonWithRetry`) on `Dispatchers.IO` and updates `_config: MutableStateFlow<RemoteUiConfig>`.
- `[RemoteConfigManager.kt:RemoteConfigManager.propagateServerConfig]` forwards `RemoteServersConfig` to `ProviderCloudSupport.applyRemoteServerConfig` and `OttMirrorClient.applyRemoteServerConfig`.

## Verification
- Run: `./gradlew testDebugUnitTest`
