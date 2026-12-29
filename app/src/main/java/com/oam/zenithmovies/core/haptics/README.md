# Haptics Subsystem (`com.oam.zenithmovies.core.haptics`)

## Overview
Persistent haptic feedback configuration and tactile waveform/one-shot dispatcher for navigation, scrolling, UI interactions, and video player gestures.

## Interface
- `[HapticPreferencesManager.kt:HapticLevel]`, `[HapticPreferencesManager.kt:HapticDuration]`, `[HapticPreferencesManager.kt:HapticConfig]` — Strength presets (`LOW`, `MEDIUM`, `STRONG`), duration multipliers (`SHORT`, `NORMAL`, `LONG`), and configuration state.
- `[HapticPreferencesManager.kt:HapticPreferencesManager]` — Thread-safe singleton (`getInstance`) exposing `configFlow`, `currentConfig`, `setEnabled`, `setLevel`, `setDuration`, `setNavigationHaptics`, `setPlayerHaptics`, and `setScrollHaptics`.
- `[ZenithHaptics.kt:ZenithHaptics]` — Tactile feedback dispatcher exposing `scrollTick`, `tick`, `click`, `heavyClick`, `doubleClick`, `gestureBound`, `success`, `error`, and `testPulse`.

## Invariants
- `[HapticPreferencesManager.kt:HapticPreferencesManager]` — Invalid persisted enum names safely fall back to `HapticLevel.MEDIUM` and `HapticDuration.NORMAL`.
- `[ZenithHaptics.kt:ZenithHaptics]` — `scrollTick` enforces a `SCROLL_TICK_COOLDOWN_MS` (`38L` ms) rate limit via `SystemClock.elapsedRealtime()`; all standard cues honor `config.isEnabled` and scoped toggles (`navigationHaptics`, `playerHaptics`, `scrollHaptics`), whereas `testPulse` overrides level/duration directly for settings previews; scaled durations are clamped to `>= 3L` ms and amplitudes to `[1, 255]`.

## Side Effects
- `[HapticPreferencesManager.kt:HapticPreferencesManager]` — Reads/writes `SharedPreferences` (`"zenith_haptic_preferences"`) and updates `_configFlow`.
- `[ZenithHaptics.kt:ZenithHaptics]` — Queries `VibratorManager` (API 31+) or `Vibrator`, triggers device vibration via `VibrationEffect` (API 26+) or legacy `vibrate`, and updates `lastScrollTickAtMs`.

## Verification
- Run: `./gradlew testDebugUnitTest`
