# Streaming

## Overview
Groups all media streaming subsystems under `com.oam.zenithmovies.streaming`, covering shared stream/state models, parallel stream health arbitration, Media3 ExoPlayer playback and resilient data sources, multi-threaded progressive and HLS downloads, subtitle parsing and ML Kit translation, LAN casting, and network/player telemetry.

## Subdirectories & Boundaries
- `cast`: [./cast/README.md](./cast/README.md) - Discovers DLNA/UPnP and Google Cast receivers on the LAN, controls DLNA playback via SOAP, and proxies header/cookie-authenticated streams locally.
- `diagnostics`: [./diagnostics/README.md](./diagnostics/README.md) - Collects privacy-sanitized OkHttp and ExoPlayer telemetry across test scenarios and exports JSON/CSV diagnostics reports.
- `download`: [./download/README.md](./download/README.md) - Manages multi-connection progressive and resumable HLS downloads, foreground service lifecycle, metadata persistence, size probing, muxing, and storage accounting.
- `engine`: [./engine/README.md](./engine/README.md) - Coordinates playback lifecycle states and probes candidate streams in parallel to select the fastest healthy source.
- `model`: [./model/README.md](./model/README.md) - Defines immutable `StreamItem`, `SubtitleItem`, media/subtitle enums, and the `PlaybackState` state machine.
- `player`: [./player/README.md](./player/README.md) - Orchestrates native Media3 ExoPlayer playback, seamless hot-swapping, MKV/Range/HLS recovery, audio/subtitle sync delay renderers, track/server formatting, and external player launch.
- `subtitles`: [./subtitles/README.md](./subtitles/README.md) - Parses `.srt`/`.vtt` cues, tracks playback cue synchronization, and performs cached on-device ML Kit subtitle translation.
