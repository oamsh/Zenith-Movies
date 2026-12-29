# Core Infrastructure (`com.oam.zenithmovies.core`)

## Overview
Foundational platform infrastructure packages shared across Zenith Movies, encapsulating hardware display refresh-rate policy and window mode control (`display`), persistent tactile feedback preferences and vibration dispatch (`haptics`), and censorship-resilient networking, DoH/NAT64 DNS, WAF cookie synchronization, and host cooldowns (`network`).

## Subdirectories & Boundaries
- **display**: [./display/README.md](./display/README.md) - `DisplayRefreshPolicy` and `DisplayRefreshManager` for 60Hz Performance Mode UI capping and Cinema Frame-Rate video cadence matching.
- **haptics**: [./haptics/README.md](./haptics/README.md) - `HapticPreferencesManager` and `ZenithHaptics` for configurable one-shot and waveform tactile feedback across navigation, scrolling, and playback.
- **network**: [./network/README.md](./network/README.md) - `AntiCensorshipDns`, `Nat64Dns`, `CookieSyncManager`, `NetworkClient`, `RemoteSourceFailures`, `UserAgent`, and `WafResolver` powering resilient HTTP, WebView, and ExoPlayer connectivity.
