# Display Refresh Control (`com.oam.zenithmovies.core.display`)

## Overview
Hardware `Display.Mode` controller and pure refresh-rate selection policy supporting a 60Hz Performance Mode UI cap and Cinema Frame-Rate cadence matching in the video player to avoid 3:2 pulldown judder.

## Interface
- `[DisplayRefreshPolicy.kt:DisplayModeCandidate]` — Immutable representation of a display mode (`modeId`, `width`, `height`, `refreshHz`).
- `[DisplayRefreshPolicy.kt:DisplayRefreshPolicy]` — Pure JVM mode selection policy exposing `selectUiRefreshMode` and `selectCinemaVideoMode`.
- `[DisplayRefreshManager.kt:DisplayRefreshManager]` — Android `Activity` window controller exposing `applyUiRefreshCap`, `applyVideoFrameRateMode`, and `restoreDefaultDisplayMode`.

## Invariants
- `[DisplayRefreshPolicy.kt:DisplayRefreshPolicy]` — Only considers candidate modes matching `activeWidth` and `activeHeight` with `refreshHz > 0f`; Performance Mode caps UI refresh selection at `PERFORMANCE_MAX_HZ` (`65.0f` Hz), preferring closest to `60f` Hz; `selectCinemaVideoMode` requires `videoFps in (1f, 240f]` and matches integer harmonic multiples `k * videoFps` within `RELATIVE_CADENCE_TOLERANCE` (`0.012f`), preferring modes `>= 47f` Hz to keep overlays/seekbars responsive.
- `[DisplayRefreshManager.kt:DisplayRefreshManager]` — No-ops below Android 6.0 (`Build.VERSION_CODES.M`); skips reassigning `window.attributes` when `preferredDisplayModeId` already equals the target `modeId`; `modeId = 0` restores the system default display mode.

## Side Effects
- `[DisplayRefreshManager.kt:DisplayRefreshManager]` — Reads `Display.supportedModes` / `Display.mode`, mutates `Activity.window.attributes.preferredDisplayModeId`, and logs switches/skips under tag `"DisplayRefreshManager"`.

## Verification
- Run: `./gradlew testDebugUnitTest`
