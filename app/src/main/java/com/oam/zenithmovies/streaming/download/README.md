# Download

## Overview
Provides multi-threaded progressive and resumable multi-track HLS downloading, foreground service orchestration, persistent download metadata and state tracking, pre-download HTTP size probing, PNG-wrapped TS segment sanitization, MediaMuxer MP4 assembly, and internal storage accounting.

## Interface
- [DownloadManagerHelper.kt:DownloadSource], [DownloadManagerHelper.kt:DownloadTarget], [DownloadManagerHelper.kt:DownloadQualityOption], [DownloadManagerHelper.kt:DownloadManagerHelper]: Resolves download sources/qualities and launches in-app or external downloads (`resolveAudioLabel`, `extractCodecLabel`, `extractHostLabel`, `resolveDownloadSources`, `startInAppDownload`, `startSystemDownload`, `resolveDirectMediaUrl`, `openInExternalDownloader`, `copyDownloadLink`).
- [DownloadMetadataManager.kt:DownloadMetadata], [DownloadMetadataManager.kt:DownloadMetadataManager]: Persists completed/active download metadata (`inferMediaType`, `saveMetadata`, `getMetadata`, `getAllMetadata`, `findMetadataForFile`, `removeMetadata`, `removeMetadataForFile`).
- [DownloadTracker.kt:DownloadTracker]: Real-time download progress/control coordinator (`DownloadItemState`, `downloads`, `startTracking`, `updateProgress`, `setWaitingForNetwork`, `togglePause`, `cancel`, `markCompleted`, `markFailed`, `removeCompletedOrFailed`, `isPaused`, `isCancelled`).
- [HlsDownloadEngine.kt:HlsDownloadEngine]: Dual-engine downloader supporting 16-connection bisecting progressive range transfers and 6-worker disk-resumable HLS transfers (`DOWNLOAD_SUBDIR`, `HLS_PARALLEL_WORKERS`, `getDownloadDirectory`, `DownloadResult`, `download`).
- [HlsDownloadService.kt:HlsDownloadService]: Foreground Android `Service` managing download lifecycle and notifications (`CHANNEL_ID`, `CHANNEL_NAME`, `ACTION_START_DOWNLOAD`, `ACTION_CANCEL_DOWNLOAD`, `ACTION_PAUSE_DOWNLOAD`, `ACTION_RESUME_DOWNLOAD`, `EXTRA_*` constants, `startDownload`).
- [HlsMuxerHelper.kt:HlsMuxerHelper]: Concatenates segment files (`concatenateSegments`) and muxes video + optional audio into MP4 via `MediaExtractor`/`MediaMuxer` (`muxTracksToMp4`).
- [HlsPlaylistParser.kt:HlsPlaylistParser]: Master and media playlist parser (`AudioTrack`, `MasterPlaylistData`, `VariantStream`, `MediaPlaylist`, `Segment`, `isMasterPlaylist`, `parseMasterPlaylistData`, `parseMasterPlaylist`, `selectBestVariant`, `parseMediaPlaylist`, `resolveUrl`).
- [HlsResumableJobState.kt:DownloadNetworkStatus], [DownloadNetworkPolicy]: Network gating policy (`OK`, `WAIT_WIFI`, `WAIT_INTERNET`, `evaluate`).
- [HlsResumableJobState.kt:HlsResumableJobState]: Disk-backed HLS segment checkpoint (`toJson`, `fromJson`, `jobWorkDir`, `loadFromDir`, `saveToDir`).
- [HlsSegmentSanitizer.kt:HlsSegmentSanitizer]: Strips disguised PNG headers preceding aligned MPEG-TS packets (`MAX_PROBE_BYTES`, `startsWithPngSignature`, `findPngMpegTsPayloadOffset`, `unwrapTsBytes`, `SanitizingDataSourceFactory`).
- [InternalStorageStats.kt:InternalStorageStats], [InternalStorageStats.kt:InternalStorageHelper]: Computes device storage and download folder allocation (`computeStatsFromRaw`, `readDeviceStorageStats`, `computeDistinctFolderBytes`, `physicalAllocatedBytes`, `formatSiStorageBytes`).
- [StreamSizeProber.kt:ProbedSizeResult], [StreamSizeProber.kt:ProbedHlsVariant], [StreamSizeProber.kt:ProbedHlsAudioTrack], [StreamSizeProber.kt:ProbedHlsMasterResult], [StreamSizeProber.kt:StreamSizeProber]: Pre-download byte-size probing (`probeProgressiveSize`, `probeHlsMaster`, `selectSampleIndices`, `estimateFromSegmentSamples`, `estimateFromBandwidth`, `parseContentRangeTotal`).
- Subdirectories: None.

## Invariants
- [HlsDownloadEngine.kt:HlsDownloadEngine.download] writes into a `.part` file via `RandomAccessFile`/`ParcelFileDescriptor` and only renames to the final `.mp4` and indexes with `MediaScannerConnection` upon completion; progressive resume validates `ETag`/`Last-Modified` and `total` before reusing saved byte ranges, and HLS resume validates matching `videoPlaylistUri` and `totalVideoSegments`.
- [HlsSegmentSanitizer.kt:HlsSegmentSanitizer.findPngMpegTsPayloadOffset] only unwraps payloads where a valid PNG signature and `IEND` chunk are followed by 5 consecutive 188-byte `0x47` MPEG-TS sync packets with non-reserved adaptation control bits.
- [HlsResumableJobState.kt:DownloadNetworkPolicy.evaluate] enforces `WAIT_INTERNET` when `!hasValidatedInternet` and `WAIT_WIFI` when `wifiOnlyEnabled && !isUnmeteredOrWifi`.
- [HlsMuxerHelper.kt:HlsMuxerHelper.muxTracksToMp4] returns `-1L` when no video track is found or `MediaMuxer` fails, allowing [HlsDownloadEngine.kt:HlsDownloadEngine] to fall back to raw stream copying.
- [HlsPlaylistParser.kt:HlsPlaylistParser.resolveUrl] preserves query parameters from `baseUrl` when resolving relative URIs without their own query string.

## Side Effects
- [HlsDownloadEngine.kt:HlsDownloadEngine] executes HTTP requests via `OkHttpClient` (with `VidSrcMovProvider` and `BingeApiProvider` interceptors and `AntiCensorshipDns` for VidSrc hosts), downloads optional `.vtt` sidecar subtitles to `filesDir/offline_subtitles`, checkpoints state in `filesDir/hls_jobs`, writes media under `Environment.getExternalStorageDirectory()/Zenith Movie/Downloads` (or `getExternalFilesDir`), reads/writes `SharedPreferences` (`"zenith_http_downloads"`), queries `ConnectivityManager` and `AppearancePreferencesManager`, and records failures in `RemoteSourceFailures`.
- [HlsDownloadService.kt:HlsDownloadService] promotes itself to a foreground service, creates and updates Android `NotificationManager` notifications, displays toasts via `ZenithToastManager`, and stops itself when `activeDownloads` empties.
- [DownloadMetadataManager.kt:DownloadMetadataManager] reads/writes `SharedPreferences` (`"zenith_downloads_metadata"`) and deletes sidecar subtitle files on `removeMetadata`.
- [DownloadTracker.kt:DownloadTracker] mutates `StateFlow` state and starts `HlsDownloadService` intents on `togglePause` and `cancel`.
- [DownloadManagerHelper.kt:DownloadManagerHelper] launches `ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION`/`ACTION_VIEW` intents, writes to `ClipboardManager`, displays toasts, and resolves intermediate URLs via `VegaMoviesProvider`.
- [StreamSizeProber.kt:StreamSizeProber] issues `HEAD` and `Range: bytes=0-0` HTTP requests via `OkHttpClient`.
- [InternalStorageStats.kt:InternalStorageHelper] reads `StorageStatsManager`/`StatFs` and calls `Os.stat` while traversing download directories.

## Verification
- Run: `./gradlew testDebugUnitTest`
