# Player

## Overview
Implements native Media3 ExoPlayer playback orchestration, resilient HTTP/Matroska/HLS data sources and extractors, real-time audio/subtitle sync delay renderers, seamless dual-player hot-swapping, track and server label formatting, TV episode mapping, and external player fallback.

## Interface
- [NativePlayerEngine.kt:NativePlayerEngine]: Core ExoPlayer controller exposing `activePlayerState`, `uiState`, `hasStartedPlayback`, `player`, callbacks (`onActivePlayerChanged`, `onRefreshExpiredStream`, `onStreamPlaybackFailed`, `onPlaybackEnded`, `onPlaybackStarted`, `onPositionUpdate`, `onEmbeddedCueReceived`, `onParsedSubtitleLoaded`, `onEmbeddedTrackSelected`, `onSubtitleTracksCleared`), `playStream`, `setAvailableSubtitles`, `retry`, `recoverIfNeeded`, `refreshCurrentFrameIfPaused`, `selectVideoQuality`, `cancelPendingSeamlessSwitch`, `switchStreamSeamlessly`, `noteProgressiveQualitySwitch`, `selectAudioTrack`, `adjustAudioDelay`, `setAudioDelay`, `resetAudioDelay`, `adjustSubtitleDelay`, `setSubtitleDelay`, `resetSubtitleDelay`, `addCustomSubtitle`, `selectSubtitleTrack`, `togglePlayPause`, `setPlaybackSpeed`, `seekTo`, `seekBy`, `setVideoShaderConfig`, `showPlaybackError`, `setExternalRefreshInProgress`, `currentActiveStream`, `currentPlaybackPositionMs`, and `release`.
- [NativePlayerEngine.kt:StreamErrorRecoveryPolicy], [NativePlayerEngine.kt:SeamlessSwitchPolicy], [NativePlayerEngine.kt:PlaybackErrorClassifier]: Pure policies for retry backoff, link-refresh vs server-failover selection, dual-player hot-swap readiness, and structured playback error classification.
- [AudioLanguageDetector.kt:AudioLanguageDetector]: Language code normalization, release text scanning, audio badge generation, and Media3 `Format` metadata extraction (`AudioMetadata`, `normalizeLanguageCode`, `getDisplayLanguage`, `detectLanguagesFromText`, `detectLanguages`, `isMultiAudio`, `buildAudioBadge`, `extractMetadata`).
- [ChainedMatroskaDataSource.kt:ChainedMatroskaDataSource]: DataSource wrapper (`Factory`) patching chained Matroska `SeekHead` references directly to `Cues` so unindexed MKVs seek without cluster scanning.
- [DelayRenderersFactory.kt:DelayRenderersFactory]: Custom `DefaultRenderersFactory` (`Delays`) shifting video and text renderer timestamps in-place for live audio/subtitle delay adjustment.
- [ExternalPlayerLauncher.kt:ExternalPlayerLauncher]: Launches external video player apps (`openStreamInExternalPlayer`) with forwarded headers and cookies.
- [ParallelDataSource.kt:ParallelDataSource]: Adaptive multi-connection HTTP Range `DataSource` (`Factory`, `setEnabled`, `isEnabled`) switching slow progressive connections (`< 1.5 MB/s`) to up to 4 parallel requests.
- [ProviderEpisodeMapper.kt:ProviderEpisodeMapper]: Maps provider season/episode groups and merges with TMDB episode DTOs (`extractSeasonNumber`, `extractEpisodeNumber`, `cleanEpisodeDisplayTitle`, `buildSeasonGroups`, `findEpisodeForTarget`, `buildTvSeasons`, `mergeProviderAndTmdbEpisodes`).
- [RangeFallbackHttpDataSource.kt:RangeFallbackHttpDataSource]: `HttpDataSource` (`Factory`) falling back to 1 MB `206 Partial Content` chunked reads when a CDN rejects unbounded `GET` with HTTP `403`, with bounded retry support for `*.workers.dev`.
- [RecoveringMatroskaExtractor.kt:RecoveringMatroskaExtractor]: `Extractor` wrapper (`Factory`) resynchronizing corrupted MKV EBML varint streams onto valid Cluster headers and synthesizing linear Cluster-aligned seeking when `Cues` are absent.
- [SafeHlsPlaylistParserFactory.kt:SafeHlsPlaylistParserFactory]: `HlsPlaylistParserFactory` rejecting non-hierarchical/opaque playlist URIs before Media3 LL-HLS reload requests.
- [ServerLabelFormatter.kt:ServerLabelFormatter]: Disambiguates duplicate server names and formats provider, audio, host, container, and subtitle count lines (`FormattedServerLabel`, `formatLabels`).
- [TrackFormatter.kt:TrackFormatter]: Formats human-readable video, audio, subtitle titles, bitrates, and language names (`audioTitle`, `audioDescription`, `videoTitle`, `videoDescription`, `subtitleTitle`, `formatBitrate`, `languageLabel`).
- Subdirectories: None.

## Invariants
- [NativePlayerEngine.kt:NativePlayerEngine.commitSeamlessSwap] detaches, clears video surface, stops, and releases the old `ExoPlayer` before binding `readyStagingPlayer` to the active view/player state to avoid concurrent `MediaCodec` `BufferQueueProducer` collisions.
- [NativePlayerEngine.kt:NativePlayerEngine.selectSubtitleTrack] disables ExoPlayer's built-in `C.TRACK_TYPE_TEXT` renderer when rendering external subtitles via `DualSubtitleOverlay` so external cues do not reload the `MediaSource` or collide with embedded cues.
- [NativePlayerEngine.kt:StreamErrorRecoveryPolicy.shouldAttemptLinkRefresh] never triggers link refresh for `local` providers, container parsing errors, or static `*.workers.dev`/`CF Worker` quota streams.
- [ParallelDataSource.kt:ParallelDataSource] never activates parallel mode for URIs marked in `RangeFallbackHttpDataSource.requiresBoundedRanges`, non-HTTP(S) schemes, or streams shorter than `16 MB`.
- [DelayRenderersFactory.kt:DelayRenderersFactory] shifts text positions by `-delays.subtitleDelayUs` and video positions by `+delays.audioDelayUs`, clamped at `0L`.

## Side Effects
- [NativePlayerEngine.kt:NativePlayerEngine] creates/releases `ExoPlayer` instances, invokes `NetworkClient.createMediaOkHttpClient`, `CookieSyncManager.mergeCookieHeaders`, `RemoteSourceFailures`, `StreamingDiagnostics`, `StreamBanditPicker`, `SubtitleRepository.downloadSubtitleFile`, `AppearancePreferencesManager`, and `PlaybackServerPreferenceManager` (persisting preferred audio language).
- [RangeFallbackHttpDataSource.kt:RangeFallbackHttpDataSource] and [ParallelDataSource.kt:ParallelDataSource] open HTTP connections via upstream `DataSource`/`HttpDataSource` factories, mutate shared static URL/host state caches (`BOUNDED_URLS`, `URL_STATES`, `HOST_LIMITS`), and spawn daemon worker threads in `ParallelDataSource`.
- [ChainedMatroskaDataSource.kt:ChainedMatroskaDataSource] issues probe range reads on upstream `DataSource` instances and caches discovered patches in `PATCH_CACHE`.
- [ExternalPlayerLauncher.kt:ExternalPlayerLauncher.openStreamInExternalPlayer] starts an Android `ACTION_VIEW` chooser activity and shows `ZenithToastManager` notifications.

## Verification
- Run: `./gradlew testDebugUnitTest`
