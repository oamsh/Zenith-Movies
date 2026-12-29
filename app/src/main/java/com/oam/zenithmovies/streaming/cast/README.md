# Cast

## Overview
Discovers local DLNA/UPnP MediaRenderer devices and Google Cast receivers on the LAN, controls DLNA SOAP `AVTransport` playback sessions, and hosts an embedded reverse HTTP Range proxy for streams requiring custom authentication headers or cookies.

## Interface
- [ZenithCastManager.kt:CastDeviceType]: Enum of supported receiver types (`DLNA_TV`, `GOOGLE_CAST`, `AIRPLAY`).
- [ZenithCastManager.kt:CastDevice]: Device descriptor (`id`, `name`, `model`, `ipAddress`, `port`, `type`, `controlUrl`, `serviceType`).
- [ZenithCastManager.kt:CastSessionState]: Observable cast discovery and playback state (`isScanning`, `devices`, `connectedDevice`, `isConnecting`, `isPlayingOnCast`, `castPositionMs`, `castDurationMs`, `activeStreamUrl`, `statusMessage`, `errorMessage`).
- [ZenithCastManager.kt:ZenithCastManager]: Main cast controller exposing `state: StateFlow<CastSessionState>`, `startDiscovery()`, `stopDiscovery()`, `resolveCastableUrl(stream)`, `castToDlnaDevice(...)`, `toggleCastPlayPause()`, `seekCastBy(deltaMs)`, `disconnectCast()`, `openSystemCastSettings(ctx)`, `launchExternalCastApp(ctx, stream, title)`, `copyCastUrlToClipboard(ctx, stream)`, and `release()`.
- Subdirectories: None.

## Invariants
- [ZenithCastManager.kt:ZenithCastManager.resolveCastableUrl] returns `stream.url` unchanged for HLS manifests (`.m3u8` / `StreamMediaType.HLS`) or streams without custom `headers` or `cookie`; `LocalCastProxyServer` is only used for non-HLS streams requiring auth headers/cookies when a site-local IPv4 interface exists.
- [ZenithCastManager.kt:ZenithCastManager.castToDlnaDevice] requires a non-null `device.controlUrl`, issues `SetAVTransportURI` before `Play`, waits 800 ms before seeking when `startPositionMs > 5000L`, and polls `GetPositionInfo` every 1500 ms while `connectedDevice?.id == device.id`.
- [ZenithCastManager.kt:ZenithCastManager.stopDiscovery] preserves any active cast connection and position-polling job, whereas [ZenithCastManager.kt:ZenithCastManager.release] cancels polling and stops `LocalCastProxyServer`.
- [ZenithCastManager.kt:ZenithCastManager.disconnectCast] cancels position polling, dispatches a UPnP `Stop` SOAP call if `controlUrl` is present, and resets session state fields.

## Side Effects
- [ZenithCastManager.kt:ZenithCastManager.startDiscovery] acquires a `WifiManager.MulticastLock` (`"ZenithCastLock"`), registers an `NsdManager.DiscoveryListener` for `_googlecast._tcp.`, and sends SSDP `M-SEARCH` UDP datagrams to `239.255.255.250:1900` followed by HTTP GET requests to parse UPnP XML descriptions.
- [ZenithCastManager.kt:ZenithCastManager.castToDlnaDevice], [ZenithCastManager.kt:ZenithCastManager.toggleCastPlayPause], [ZenithCastManager.kt:ZenithCastManager.seekCastBy], [ZenithCastManager.kt:ZenithCastManager.disconnectCast], and position polling send HTTP POST SOAP requests via `OkHttpClient`.
- [ZenithCastManager.kt:ZenithCastManager.resolveCastableUrl] binds a local `ServerSocket` (`LocalCastProxyServer`) on `0.0.0.0:0` and spawns daemon/worker threads that proxy `GET`/`HEAD` `Range` requests upstream using `NetworkClient.createMediaOkHttpClient` and `CookieSyncManager.getCookie`.
- [ZenithCastManager.kt:ZenithCastManager.openSystemCastSettings] and [ZenithCastManager.kt:ZenithCastManager.launchExternalCastApp] launch Android `Activity` intents (`ACTION_CAST_SETTINGS`, `ACTION_SETTINGS`, `ACTION_VIEW` chooser); [ZenithCastManager.kt:ZenithCastManager.copyCastUrlToClipboard] writes to `ClipboardManager`.

## Verification
- Run: `./gradlew testDebugUnitTest`
