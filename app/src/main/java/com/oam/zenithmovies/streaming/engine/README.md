# Engine

## Overview
Coordinates high-level playback lifecycle state transitions and performs parallel HTTP probing and ranking across candidate streams to select the fastest healthy source for playback.

## Interface
- [HybridStreamingEngine.kt:HybridStreamingEngine]: State coordinator exposing `playbackState: StateFlow<PlaybackState>`, `setResolving(message)`, `updateResolvingStatus(message)`, `setError(message)`, `handleCapturedStream(stream)`, and `stop()`.
- [StreamFastArbiter.kt:StreamFastArbiter]: Parallel stream health prober and selector exposing `ProbeResult`, `clearCache()`, `probeStream(stream, client)`, `probeStreamsParallel(streams, client)`, `findFastestHealthyStream(candidates, preferredAudio, failedUrls, client)`, `preWarmCandidates(candidates, preferredAudio, maxProbes, client)`, and internal helpers `isUnplayableHlsSample(sampleText)` and `buildProbeRequest(stream, rangeHeader)`.
- Subdirectories: None.

## Invariants
- [HybridStreamingEngine.kt:HybridStreamingEngine.updateResolvingStatus] ignores blank messages and only updates `playbackState` when the current state is `PlaybackState.Resolving` or `PlaybackState.Idle`.
- [StreamFastArbiter.kt:StreamFastArbiter] caches probe results in `healthCache` for `CACHE_TTL_MS` (3 minutes) and immediately rejects URLs whose host is flagged in `RemoteSourceFailures.isHostUnreachable`, URLs returning `text/html` (for non-`.m3u8`), audio-only/token-rejected HLS samples, or `*.workers.dev` progressive streams failing a second byte-range check (`bytes=65536-131071`).
- [StreamFastArbiter.kt:StreamFastArbiter.probeStream] automatically promotes progressive candidates whose `Content-Type` or URL indicates HLS to `StreamMediaType.HLS` (`MimeTypes.APPLICATION_M3U8`, `isDirectFile = false`).
- [StreamFastArbiter.kt:StreamFastArbiter.findFastestHealthyStream] probes up to 8 eligible candidates in parallel and falls back to the first unfailed reachable candidate if all probed streams fail.

## Side Effects
- [StreamFastArbiter.kt:StreamFastArbiter] performs HTTP `GET` (and bounded `Range`) network calls using `OkHttpClient` instances derived from `NetworkClient.defaultOkHttpClient` (and `NetworkClient.ipv4PreferringDns` when cookies contain `t_hash_t=` or `hd=on`), resolves MovieBox origins via `ProviderCloudSupport.getDynamicUrl`, invalidates DNS via `AntiCensorshipDns.invalidateHost` and records unreachable hosts in `RemoteSourceFailures` on connect failures, and queries `StreamBanditPicker` for ranking bonuses.
- [HybridStreamingEngine.kt:HybridStreamingEngine] mutates `_playbackState` and writes Android `Log` entries.

## Verification
- Run: `./gradlew testDebugUnitTest`
