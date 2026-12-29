# downloads

## Overview
Jetpack Compose screen implementation for managing active and completed offline media downloads in `com.oam.zenithmovies.ui.screens.downloads`. It displays device internal storage usage, active transfer progress cards with pause/resume/cancel controls, category filtering, Wi-Fi-only toggle, multi-select batch deletion, and offline playback launching.

## Interface
- `[DownloadsScreen.kt:CompletedMovieFile]` — Data class representing a scanned local `.mp4`/`.mkv` download (`name`, `path`, `sizeText`, `dateModified`, `audioInfo`, `mediaType`, `subtitlePath`, `subtitleLabel`).
- `[DownloadsScreen.kt:DownloadsFilterTab]` — Enum (`ALL`, `MOVIES`, `SERIES`) defining filter tabs for active and completed downloads.
- `[DownloadsScreen.kt:DownloadsScreen]` — `@Composable` screen accepting `onExploreClick: () -> Unit = {}` that renders storage metrics, active downloads, completed offline files, batch selection controls, and an empty state CTA.
- Subdirectories: None

## Invariants
- `[DownloadsScreen.kt:DownloadsScreen]`: `refreshCompletedFiles` scans `Environment.getExternalStorageDirectory()/Zenith Movie/Downloads`, `context.getExternalFilesDir(null)/Zenith Movie/Downloads`, and `Environment.DIRECTORY_DOWNLOADS/ZenithMovies` for regular `.mp4`/`.mkv` files larger than `500_000L` bytes that do not end with `.part` or start with `.`, deduplicating by `file.absolutePath`.
- `[DownloadsScreen.kt:DownloadsScreen]`: `selectedPaths` is intersected with currently discovered file paths on refresh, and `selectionMode` resets to `false` when no completed files remain; `CompletedMovieFile.subtitlePath` is retained only when the referenced subtitle file exists on disk.
- `[DownloadsScreen.kt:DownloadsScreen]`: `DownloadsFilterTab` partitions both `activeDownloads` and `filteredCompletedFiles` by `mediaType == "tv"` (`SERIES`) vs `mediaType != "tv"` (`MOVIES`).
- `[DownloadsScreen.kt:DownloadsScreen]`: Periodic storage stats polling (`delay(2000L)`) runs only while `allActiveDownloads.isNotEmpty()`.

## Side Effects
- `[DownloadsScreen.kt:DownloadsScreen]`: Scans external/app download directories and reads device storage statistics (`InternalStorageHelper.readDeviceStorageStats`) on `Dispatchers.IO`; reads and deletes metadata via `DownloadMetadataManager`.
- `[DownloadsScreen.kt:DownloadsScreen]`: Deletes local media files (`File.delete()`) on single-item, batch, or Delete All actions; mutates `AppearancePreferencesManager.setWifiOnlyDownloads`, controls `DownloadTracker.togglePause` / `DownloadTracker.cancel`, triggers `ZenithHaptics`, and launches playback via `PlayerActivity.launch` (with `Intent.ACTION_VIEW` `video/mp4` fallback).

## Verification
- Run: `./gradlew testDebugUnitTest`
