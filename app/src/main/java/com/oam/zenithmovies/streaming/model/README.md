# Model

## Overview
Defines the immutable streaming domain models, media protocol/subtitle source enums, and playback lifecycle state machine shared across the engine, player, download, cast, and subtitle packages.

## Interface
- [StreamModels.kt:StreamMediaType]: Enum of stream protocols (`HLS`, `DASH`, `PROGRESSIVE`).
- [StreamModels.kt:SubtitleSource]: Enum of subtitle origins (`SERVER`, `EMBEDDED`, `OPENSUBTITLES`, `LOCAL`).
- [StreamModels.kt:SubtitleItem]: Sideloaded or sniffed subtitle descriptor (`url`, `language`, `label`, `mimeType`, `source`, `releaseName`).
- [StreamModels.kt:StreamItem]: Resolved stream payload (`url`, `headers`, `cookie`, `mediaType`, `mimeType`, `title`, `subtitles`, `fallbackUrl`, `providerId`, `providerName`, `serverName`, `qualityBadge`, `audioInfo`, `audioLanguages`, `isMultiAudio`, `isDirectFile`, `stripDefaultReferer`) and `getAudioBadge()`.
- [StreamModels.kt:PlaybackState]: Sealed playback state machine (`Idle`, `Resolving`, `PlayingNative`, `Error`).
- Subdirectories: None.

## Invariants
- [StreamModels.kt:StreamItem.getAudioBadge] prioritizes `isMultiAudio || audioLanguages.size > 1` before inspecting `audioInfo` text and falls back to `"Hindi"`, `"Tamil"`, `"Telugu"`, or `"English"` based on `audioLanguages`.
- [StreamModels.kt:StreamItem] defaults `mediaType` to `StreamMediaType.HLS`, `mimeType` to `"application/vnd.apple.mpegurl"`, and `stripDefaultReferer` to `false`.

## Side Effects
- None.

## Verification
- Run: `./gradlew testDebugUnitTest`
