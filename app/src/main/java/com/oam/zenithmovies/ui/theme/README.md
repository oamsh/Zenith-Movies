# Theme

## Overview
Provides ZenithMovies' Material 3 typography, base color tokens, dark/light `ZenithColors` palettes (including liquid glass tint parameters), and wallpaper-driven Material You dynamic accent resolution across stock Android and OEM skins.

## Interface
- `[Color.kt:Purple80]`, `[Color.kt:PurpleGrey80]`, `[Color.kt:Pink80]`, `[Color.kt:Purple40]`, `[Color.kt:PurpleGrey40]`, `[Color.kt:Pink40]`: Base Material palette color constants.
- `[Type.kt:Typography]`: Default Material 3 `Typography` configuration (`bodyLarge`).
- `[Theme.kt:ZenithColors]`: `@Immutable` theme token model holding surface, text, glass tint/blur, and accent colors.
- `[Theme.kt:DarkZenithColors]`, `[Theme.kt:LightZenithColors]`: Default dark and light `ZenithColors` instances.
- `[Theme.kt:buildDarkZenithColors]`, `[Theme.kt:buildLightZenithColors]`: Builders producing `ZenithColors` with interpolated liquid glass tints and resolved accents.
- `[Theme.kt:LocalZenithColors]`: `staticCompositionLocalOf` providing the active `ZenithColors`.
- `[Theme.kt:ZenithTheme]`: Accessor object exposing `@Composable val colors: ZenithColors`.
- `[Theme.kt:ZenithMoviesTheme]`: Root `@Composable` theme wrapper resolving theme mode, accent mode, performance-mode glass policy, and `MaterialTheme`.
- `[MaterialYouAccentResolver.kt:ResolvedDynamicAccent]`: Data class holding resolved `accentArgb`, `onAccentArgb`, `sourceLabel`, `oemUiLabel`, and `isSystemWallpaperSupported`.
- `[MaterialYouAccentResolver.kt:ThemeOverlaySeedInfo]`: Parsed `seedArgb` and `colorSource` from system theme overlay JSON.
- `[MaterialYouAccentResolver.kt:MaterialYouAccentResolver]`: Singleton object exposing `DEFAULT_RED_ARGB`, `isWallpaperDynamicSupported`, `detectOemUiLabel`, `resolveDynamicAccent`, `extractSeedFromThemeOverlayJson`, `extractThemeOverlayInfo`, `selectBestWallpaperSeedColor`, `harmonizeAccentForDarkUi`, `harmonizeAccentForLightUi`, `sanitizeCustomAccentForUi`, `sanitizeCustomAccentForDarkUi`, `computeOnAccentArgb`, `relativeLuminance`, `parseHexColorArgb`, `formatHexRgb`, `colorFromArgb`, `rgbToHsv`, `hsvToRgb`, and `internal` helpers `extractSeedColorsFromPixels`, `selectDynamicAccentFromInputs`, `isUntouchedAospBaseline`.

## Invariants
- `[Theme.kt:ZenithMoviesTheme]` always provides `[Theme.kt:LocalZenithColors]` via `CompositionLocalProvider` around `MaterialTheme` with `[Type.kt:Typography]`, and gates liquid glass via `PerformanceModePolicy.effectiveLiquidGlassEnabled`.
- `[Theme.kt:buildDarkZenithColors]` and `[Theme.kt:buildLightZenithColors]` clamp `blurAmount` and `glassEffectAmount` to `[0f, 1f]` and linearly interpolate `glassSurfaceTint`, `glassModalTint`, and `glassDropletTint` alphas.
- `[MaterialYouAccentResolver.kt:MaterialYouAccentResolver.selectDynamicAccentFromInputs]` selects raw accents in priority order (matching preset overlay -> preset overlay seed -> non-baseline/matching Monet primary -> overlay seed -> best wallpaper seed -> Monet primary -> `DEFAULT_RED_ARGB`) before harmonizing for dark/light UI and computing foreground contrast.
- `[MaterialYouAccentResolver.kt:MaterialYouAccentResolver.computeOnAccentArgb]` returns dark foreground (`0xFF0B0C10`) when WCAG relative luminance is `> 0.44f` and white (`0xFFFFFFFF`) otherwise.
- `[MaterialYouAccentResolver.kt:MaterialYouAccentResolver.sanitizeCustomAccentForUi]` raises dark-mode custom colors with `value < 0.35f` to `0.55f` (via `sanitizeCustomAccentForDarkUi`) and clamps bright low-saturation pastels (`value > 0.84f && sat < 0.45f`) on light UI.
- `[MaterialYouAccentResolver.kt:MaterialYouAccentResolver.extractSeedColorsFromPixels]` skips pixels with `alpha < 128` or `value < 0.08f`, separates neutrals (`sat < 0.14f`), buckets chromatic hues across 24 `15f`-degree sectors, and returns up to 3 seeds spaced at least `28f` degrees apart.

## Side Effects
- `[Theme.kt:ZenithMoviesTheme]` collects `AppearancePreferencesManager.getInstance(context).configFlow`, registers a `LifecycleEventObserver` for `ON_RESUME`, and when `accentMode == AppAccentMode.MATERIAL_YOU`, registers a `WallpaperManager.OnColorsChangedListener` (API 27+) and a `Settings.Secure` `ContentObserver` on `"theme_customization_overlay_packages"` (unregistered on dispose).
- `[MaterialYouAccentResolver.kt:MaterialYouAccentResolver.resolveDynamicAccent]` reads `Settings.Secure` (`"theme_customization_overlay_packages"`), queries `WallpaperManager` (`getWallpaperColors`, `wallpaperInfo?.loadThumbnail`, `peekDrawable`/`drawable`, `getWallpaperFile`), and allocates/recycles temporary `Bitmap` instances during wallpaper color sampling.

## Verification
- Run: `./gradlew testDebugUnitTest`
