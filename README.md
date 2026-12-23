# Zenith Movies

**A native Android streaming & media discovery application built with 100% Kotlin, Jetpack Compose, Media3 ExoPlayer, Liquid Glass optics, and an on-device AI engine.**

> **Current Release:** `v1.1.0` (Build `11`) · **Package:** `com.oam.zenithmovies` · **Min SDK:** `24` (Android 7.0) · **Target / Compile SDK:** `36` (`arm64-v8a`)

---

## Table of Contents

- [Overview](#overview)
- [Stack](#stack)
- [Build and Dev](#build-and-dev)
- [Key Capabilities](#key-capabilities)
  - [On-Device AI Suite (Zero External APIs)](#on-device-ai-suite-zero-external-apis)
  - [Dual Streaming Architecture](#dual-streaming-architecture)
  - [Media3 ExoPlayer & Subtitle Intelligence](#media3-exoplayer--subtitle-intelligence)
  - [Resumable Multi-Thread & HLS Downloader](#resumable-multi-thread--hls-downloader)
  - [Anti-Censorship Networking & WAF Handling](#anti-censorship-networking--waf-handling)
  - [Liquid Glass UI & Performance Mode](#liquid-glass-ui--performance-mode)
  - [Remote Config, Cryptographic OTA & Local Backup](#remote-config-cryptographic-ota--local-backup)
- [System Architecture](#system-architecture)
  - [Layered Architecture Diagram](#layered-architecture-diagram)
  - [Stream Arbitration & AI Feedback Flow](#stream-arbitration--ai-feedback-flow)
  - [OTA Update & Remote Config Pipeline](#ota-update--remote-config-pipeline)
- [File System Hierarchy](#file-system-hierarchy)
- [Provider & Extractor Ecosystem](#provider--extractor-ecosystem)

---

## Overview

**Zenith Movies** combines TMDB metadata discovery, artist/genre search, multi-provider parallel stream extraction, and curated OTT platform feeds inside an AMOLED-first Jetpack Compose interface. Rather than relying on backend proxy servers or paid cloud AI APIs, Zenith runs stream arbitration, reinforcement-learning server ranking, personalized recommendations, GPU video sharpening, subtitle translation, and encrypted DNS-over-HTTPS resolution **directly on the user's device**.

---

## Stack

<p align="left">

[![Kotlin](https://img.shields.io/badge/Kotlin-2.2.10-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack_Compose-2026.02.01-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white)](https://developer.android.com/compose)
[![Material 3](https://img.shields.io/badge/Material_3-Material_You-E50914?style=for-the-badge&logo=materialdesign&logoColor=white)](https://m3.material.io/)
[![Media3 ExoPlayer](https://img.shields.io/badge/Media3_ExoPlayer-1.5.1-3DDC84?style=for-the-badge&logo=android&logoColor=black)](https://developer.android.com/media/media3)
[![OkHttp](https://img.shields.io/badge/OkHttp-4.12.0-111111?style=for-the-badge&logo=square&logoColor=white)](https://square.github.io/okhttp/)
[![Retrofit](https://img.shields.io/badge/Retrofit-2.11.0-48B983?style=for-the-badge&logo=square&logoColor=white)](https://square.github.io/retrofit/)
[![Coil](https://img.shields.io/badge/Coil-2.7.0-00A6E9?style=for-the-badge&logo=kotlin&logoColor=white)](https://coil-kt.github.io/coil/)
[![ML Kit](https://img.shields.io/badge/ML_Kit-Translate-FF6F00?style=for-the-badge&logo=google&logoColor=white)](https://developers.google.com/ml-kit)
[![WorkManager](https://img.shields.io/badge/WorkManager-2.10.0-0F9D58?style=for-the-badge&logo=android&logoColor=white)](https://developer.android.com/topic/libraries/architecture/workmanager)

</p>

| Layer | Technology | Version | Role |
| :--- | :--- | :--- | :--- |
| **Language & Build** | Kotlin / Android Gradle Plugin | `2.2.10` / `9.2.1` | 100% Kotlin codebase, Java 11 bytecode target |
| **UI Toolkit** | Jetpack Compose BOM & Material 3 | `2026.02.01` | Declarative UI, animated transitions & dynamic theming |
| **Optical Glass** | `io.github.kyant0:backdrop` | `1.0.6` | Real-time Liquid Glass lens blur & backdrop refraction |
| **Video Engine** | AndroidX Media3 (`ExoPlayer`, `HLS`, `DASH`, `Effect`) | `1.5.1` | Adaptive streaming, custom DataSources & GL video effects |
| **Codec Extension** | Jellyfin Media3 FFmpeg Decoder | `1.5.0+1` | Software decoding fallback for AC3/EAC3/DTS/multi-audio |
| **Networking** | OkHttp + Retrofit + Gson | `4.12.0` / `2.11.0` / `2.10.1` | Connection pooling, DoH interception, REST & JSON parsing |
| **HTML & Web** | Jsoup & AndroidX WebKit | `1.18.3` / `1.12.1` | Server-side parsing, headless embed sniffing & cookie sync |
| **Images** | Coil Compose | `2.7.0` | Disk/memory image pipeline tuned by Performance Mode |
| **On-Device ML** | Google ML Kit Translate | `17.0.3` | Offline subtitle translation with downloaded language models |
| **Concurrency & Jobs** | Kotlin Coroutines & WorkManager | `1.8.1` / `2.10.0` | Structured parallel resolution & periodic OTA/config sync |
| **Testing** | JUnit 4 & AndroidX Test | `4.13.2` / `1.3.0` | Pure JVM unit test suites across all architecture layers |

---

## Build and Dev

0. Set up **Android Studio**, **JDK 17**, and **Android SDK (API 36)** if you haven't already. [Guide](https://developer.android.com/studio/install)

1. Clone
   ```bash
   git clone https://github.com/oamsh/Zenith-Movies.git
   ```
   ```bash
   cd Zenith-Movies
   ```

2. Configure API & SDK paths
   ```bash
   cp local.properties.example local.properties
   ```
   Set `sdk.dir` and `TMDB_API_KEY` inside `local.properties` (or pass `-PTMDB_API_KEY=...` / `TMDB_API_KEY` env var). Optionally copy `keystore.properties.example` to `keystore.properties` for local signed release builds.

3. Run Unit Tests (`255` tests)
   ```bash
   ./gradlew testDebugUnitTest
   ```
   *(On Windows PowerShell use `.\gradlew.bat testDebugUnitTest`.)*

4. Dev (install & launch Debug build on a connected device/emulator)
   ```bash
   ./gradlew installDebug
   ```

5. Build Debug / Signed Release APK
   ```bash
   ./gradlew assembleDebug
   ./gradlew assembleRelease
   ```
   Official Android app signing docs: [Sign your app](https://developer.android.com/studio/publish/app-signing)

### Automated GitHub Actions Release Pipeline

Pushing a bumped `VERSION_CODE` and `VERSION_NAME` in `version.properties` to `master` (or pushing a `v*` tag) triggers `.github/workflows/android-build.yml`:
1. Validates version metadata and signing secrets (`ANDROID_KEYSTORE_BASE64`, `TMDB_API_KEY`, store/key credentials).
2. Runs `./gradlew testDebugUnitTest`.
3. Builds and signs `ZenithMovies.apk` via `./gradlew assembleRelease` and verifies the APK signature with `apksigner`.
4. Computes `checksums.txt` (`sha256sum`) and publishes `ZenithMovies.apk`, checksums, and `RELEASE_NOTES.md` to the GitHub Release.
5. `update.json` is then updated with the verified release SHA-256 so existing app installations receive the OTA prompt automatically.

---

## Key Capabilities

### On-Device AI Suite (Zero External APIs)

All intelligence lives in `com.oam.zenithmovies.ai` and executes locally with zero external AI keys or telemetry:

1. **"For You" Recommendation & Mood Engine (`OnDeviceRecommendationEngine`)**
   - Builds a local taste vector from watch history, completion ratios, regional/original language preferences, and media type (`Movie` vs. `TV Series`).
   - Powers instant **Mood Pills**, **"For You"**, and **"Because You Watched \<Title\>"** rows across both movies and TV shows (can be toggled in *Settings*).
2. **Self-Learning Server Auto-Picker (`StreamBanditPicker`)**
   - Uses a Multi-Armed Bandit Reinforcement Learning model (UCB1 / Thompson Sampling) partitioned by connection type (**Wi-Fi** vs. **Mobile Data**).
   - Continuously observes resolve latency, playback startup failures, and stall events to automatically reorder providers for each user's ISP/network.
3. **Real-Time GPU Video Sharpening & Cinema Ambilight Glow (`VideoShaderEnhancer`)**
   - Attaches lightweight OpenGL / Media3 `Effect` shaders (`DelayRenderersFactory` + ExoPlayer video effects) for AMD CAS-style adaptive sharpening on 480p/720p streams.
   - Performs live frame-border color sampling to drive subtle **Cinema Ambilight Glow** behind non-16:9 letterbox bars, controllable live from the player's **AI Enhance** dialog.

### Dual Streaming Architecture

- **Default Multi-Cloud Mode:** Unified TMDB-backed catalog (`MoviesScreen`, `TvShowsScreen`, `HomeScreen`) with regional/content-region filtering (`ContentRegionManager`), **Artist & Genre Search**, **Watch Trailer** (YouTube-resolved matching the active TV season), and parallel stream hedging across 15+ prioritized providers.
- **OTT Mode (`OttMirrorClient` & `OttMirrorStreamResolver`):** Dedicated platform feeds (**All OTT**, **Netflix**, **Prime Video**, **Disney+**) with separated Movies & TV Shows tabs, official title logos, full-season episode sync, watch history (`Continue Watching` + Resume / Start Over), and non-blocking background session pre-warming.
- **Quick Floating Switch:** A Liquid Glass floating switch pill on Home transitions smoothly between Default Mode and OTT Mode, synchronized with scroll auto-hide and Performance Mode gating.

### Media3 ExoPlayer & Subtitle Intelligence

- **Resilient Data Sources (`streaming/player/`):**
  - `ChainedMatroskaDataSource` & `RecoveringMatroskaExtractor` for resilient MKV seeking and recovery.
  - `RangeFallbackHttpDataSource` & `ParallelDataSource` for multi-range HTTP throughput and server stall recovery.
  - `SafeHlsPlaylistParserFactory` to sanitize malformed HLS manifests and audio-only variants.
- **Instant Quality Hot-Swap & Cinema Display:** Dual-player stream pre-buffering for glitch-free resolution switching, automatic **Display Refresh Rate Matching** (`DisplayRefreshManager` / `DisplayRefreshPolicy`), Picture-in-Picture (`PipSessionStore`), Cast support (`ZenithCastManager`), and one-tap **External Player** forwarding (VLC / MX Player) with headers and cookies preserved.
- **Smart Hybrid Subtitles (`streaming/subtitles/`):**
  - Defaults to native server/embedded tracks to prevent subtitle out-of-sync clutter, while keeping on-demand online search (`SearchSubtitlesDialog`) available.
  - Supports **Dual Subtitles** (`DualSubtitleManager`), configurable millisecond offset sync, thumbnail VTT filtering, and **Google ML Kit** offline on-device subtitle translation (`SubtitleTranslationManager`).

### Resumable Multi-Thread & HLS Downloader

- Powered by a dedicated foreground service (`HlsDownloadService`) and `HlsDownloadEngine`:
  - **Pre-Download Size Probing (`StreamSizeProber`):** Inspects HTTP `Content-Length` / HLS bitrate estimates before queuing.
  - **Multi-Audio & Subtitle HLS Muxing (`HlsMuxerHelper`):** Packages selected audio tracks and captions cleanly alongside video segments with `HlsSegmentSanitizer`.
  - **Resumable Queue (`HlsResumableJobState`):** Supports pause/resume, persisted progress (`DownloadMetadataManager`), and Wi-Fi-only scheduling (`Waiting for Wi-Fi` auto-resume).

### Anti-Censorship Networking & WAF Handling

- **Encrypted DNS-over-HTTPS (`AntiCensorshipDns`):** Built-in DoH resolvers (**Cloudflare `1.1.1.1`**, **Google `8.8.8.8`**, **AdGuard DNS `/resolve`**, or **System Default**) with a live **Test Speed** latency benchmark inside Settings.
- **IPv6 / NAT64 & Cookie Bridging:** `Nat64Dns` synthesis, `CookieSyncManager` synchronization between OkHttp and Android `WebView`, and `WafResolver` / `WafSolverDialog` clearance bridge when hosts present verification gates.
- **Deep Provider Health Inspector (`ProviderHealthInspector`):** One-tap **Test** action in *Settings -> Stream Providers & Priority* executes live endpoint & CDN probes across active providers and reports `HEALTHY`, `DEGRADED`, or `OFFLINE` badges with measured latency.

### Liquid Glass UI & Performance Mode

- **Optical Refraction & Dynamic Ambiance:** Powered by `io.github.kyant0:backdrop` (`LiquidGlassComponents`) and quantized HSV poster palette extraction (`AmbientPosterBackdrop` / `PosterPaletteExtractor`).
- **Dynamic Motion & Ergonomics:**
  - Fixed-frame Hero carousel with smooth poster/metadata crossfade and elastic indicator dots.
  - 5-second dynamic multi-poster cycling on Details screens (auto-paused when only one poster exists) plus scroll-driven artwork fade, scale, and mist blur.
  - Selectable GPU-accelerated scroll animations (`ScrollAnimationModifiers`), 6 custom seekbar styles (`PlayerSeekbarCanvas`), Material You / custom accent theming (`MaterialYouAccentResolver`), and **6-tier Haptic Feedback** (`ZenithHaptics`).
- **Performance Mode (`PerformanceModePolicy`):** Scales down heavy blur shaders, transition overlays, scroll animations, and Coil memory/bitmap cache footprint for low-end or battery-constrained devices.

### Remote Config, Cryptographic OTA & Local Backup

- **Zero-Update Remote Config (`RemoteConfigManager` & `remote-config.json`):** Dynamically updates provider base domains, active endpoints, and remote theme overrides via WorkManager (`OtaAndConfigSyncWorker`) without shipping a new APK.
- **Hardened OTA Self-Updater (`OtaUpdateManager` & `ApkSecurityVerifier`):** Fetches `update.json` over HTTPS, downloads via resumable HTTP `Range` into app-private storage, verifies **SHA-256 checksum**, **package name**, **monotonic `versionCode`**, and **signing certificate parity** before launching Android's package installer.
- **Offline JSON Backup (`UserDataSyncManager`):** Complete privacy-first export/import of watch progress, server rankings, playback preferences, and UI settings with zero cloud account requirements.

---

## System Architecture

### Layered Architecture Diagram

```mermaid
flowchart TB
    subgraph UI["Presentation Layer (Jetpack Compose + Material 3)"]
        Screens["MainScreen · HomeScreen · MoviesScreen · TvShowsScreen<br/>DetailsScreens · DownloadsScreen · SettingsScreen"]
        PlayerUI["PlayerActivity (Landscape + PiP)<br/>NativePlayerControls · TrackSelectionDialog · AI Enhance"]
        Effects["LiquidGlassComponents · AmbientPosterBackdrop<br/>ScrollAnimationModifiers · ZenithHaptics"]
    end

    subgraph State["State & Repository Layer"]
        VM["HomeViewModel"]
        Repos["MovieRepository · SubtitleRepository · WatchProgressRepository<br/>UserDataSyncManager · AppearancePreferencesManager · StreamPreferencePolicy"]
    end

    subgraph Domain["Arbitration & On-Device AI Layer"]
        Engine["HybridStreamingEngine"]
        Arbiter["StreamFastArbiter (Parallel Hedging & Timeout Control)"]
        AI["OnDeviceRecommendationEngine · StreamBanditPicker (UCB1 RL)<br/>VideoShaderEnhancer (CAS Sharpening + Ambilight)"]
    end

    subgraph Data["Extraction, Playback & Networking Layer"]
        TMDB["TmdbApiService (Retrofit + OkHttp)"]
        Providers["MultiProviderResolver · Individual Fast Extractors<br/>OttMirrorStreamResolver · WebViewEmbedSniffer · ProviderHealthInspector"]
        Media["NativePlayerEngine (Media3 ExoPlayer + FFmpeg)<br/>ChainedMatroskaDataSource · HlsDownloadEngine · DualSubtitleManager"]
        Net["NetworkClient · AntiCensorshipDns (DoH) · Nat64Dns<br/>WafResolver · CookieSyncManager"]
    end

    subgraph Ops["Sync, Remote Config & OTA"]
        Remote["RemoteConfigManager (remote-config.json)"]
        OTA["OtaUpdateManager · ApkSecurityVerifier (update.json)"]
        Worker["OtaAndConfigSyncWorker (WorkManager)"]
    end

    Screens --> VM --> Repos
    PlayerUI --> Media
    Effects --> Screens
    Repos --> TMDB
    Repos --> AI
    Engine --> Arbiter --> Providers
    Arbiter --> AI
    Providers --> Net
    Media --> Net
    Worker --> Remote --> Providers
    Worker --> OTA --> PlayerUI
```

### Stream Arbitration & AI Feedback Flow

```mermaid
sequenceDiagram
    actor User
    participant Details as Details Screen
    participant Bandit as StreamBanditPicker (RL)
    participant Arbiter as StreamFastArbiter
    participant Providers as Parallel Providers
    participant Player as NativePlayerEngine (ExoPlayer + GPU Shader)

    User->>Details: Tap Play
    Details->>Bandit: Request server priority for network (Wi-Fi / Cellular)
    Bandit-->>Details: Ordered provider IDs (UCB1 latency + reliability score)
    Details->>Arbiter: Resolve streams with pre-warmed cache check
    par Hedged Concurrent Extraction
        Arbiter->>Providers: Probe top-ranked direct & CDN extractors
        Providers-->>Arbiter: StreamItem list (4K/1080p/720p, audio, native subs)
    end
    Arbiter-->>Player: Fastest valid stream + quality variants
    Player->>Player: Attach VideoShaderEnhancer (CAS + Ambilight) & Smart Hybrid Subtitles
    Player-->>Bandit: Report startup latency, success, or stall outcome
```

### OTA Update & Remote Config Pipeline

```mermaid
flowchart LR
    Boot["ZenithApp.onCreate()"] --> Worker["OtaAndConfigSyncWorker"]
    Worker -->|"Fetch HTTPS"| RC["remote-config.json"]
    RC -->|"Hot-swap domains & UI config"| Cloud["ProviderCloudSupport"]
    Worker -->|"Fetch HTTPS"| Manifest["update.json"]
    Manifest -->|"versionCode > installed"| Dialog["OtaUpdateDialog (Liquid Glass)"]
    Dialog -->|"User Accepts"| DL["Resumable HTTP Range Download<br/>(filesDir/ota_updates/)"]
    DL --> Verify["ApkSecurityVerifier<br/>SHA-256 · Package ID · Cert Match"]
    Verify -->|"Verified"| Installer["Android PackageInstaller"]
```

---

## File System Hierarchy

```text
ZenithMovies/
├── .github/
│   └── workflows/
│       └── android-build.yml                 # CI/CD: unit tests, signed release APK, SHA-256, GitHub Release
├── gradle/
│   └── libs.versions.toml                    # Centralized Gradle version catalog
├── app/
│   ├── build.gradle.kts                      # BuildConfig injection, release signing, ABI & SDK config
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml           # ZenithApp, MainActivity, PiP PlayerActivity, HlsDownloadService
│       │   ├── assets/                       # Bundled provider endpoint maps & sandboxed JS modules
│       │   ├── res/
│       │   │   ├── drawable/                 # Vector drawables (incl. ic_youtube_red.xml)
│       │   │   └── xml/                      # FileProvider paths, backup & data extraction rules
│       │   └── java/com/oam/zenithmovies/
│       │       ├── MainActivity.kt           # Single-activity Compose host
│       │       ├── ZenithApp.kt              # App init, Coil cache profile, background warmup & sync
│       │       ├── ai/                       # Zero-API On-Device AI Modules
│       │       │   ├── OnDeviceRecommendationEngine.kt
│       │       │   ├── StreamBanditPicker.kt
│       │       │   └── VideoShaderEnhancer.kt
│       │       ├── core/
│       │       │   ├── display/              # Cinema refresh-rate detection & switching policy
│       │       │   ├── haptics/              # Configurable 6-tier haptic engine
│       │       │   └── network/              # DoH (Cloudflare/Google/AdGuard), NAT64, cookies, WAF solver
│       │       ├── data/
│       │       │   ├── api/                  # TMDB REST client & DTO models
│       │       │   ├── provider/             # Direct CDN, encrypted JSON, embed & OTT extractors
│       │       │   │   ├── ArrowTvProvider.kt
│       │       │   │   ├── BingrProvider.kt
│       │       │   │   ├── CastleProvider.kt
│       │       │   │   ├── CinejoyProvider.kt
│       │       │   │   ├── DahmerTvProvider.kt
│       │       │   │   ├── FreekzProvider.kt
│       │       │   │   ├── HdHub4uProvider.kt
│       │       │   │   ├── MovieBoxWebProvider.kt
│       │       │   │   ├── MoviesModProvider.kt
│       │       │   │   ├── MovyProvider.kt
│       │       │   │   ├── MultiProviderResolver.kt
│       │       │   │   ├── NetOutProvider.kt
│       │       │   │   ├── OttMirrorClient.kt
│       │       │   │   ├── OttMirrorStreamResolver.kt
│       │       │   │   ├── ProviderCloudSupport.kt
│       │       │   │   ├── ProviderHealthInspector.kt
│       │       │   │   ├── SevenMoviesProvider.kt
│       │       │   │   ├── StreamCacheManager.kt
│       │       │   │   ├── TitleMatcher.kt
│       │       │   │   ├── TrailerResolver.kt
│       │       │   │   ├── VidFastProvider.kt
│       │       │   │   ├── VidLinkProvider.kt
│       │       │   │   ├── VidVaultProvider.kt
│       │       │   │   ├── VidyProvider.kt
│       │       │   │   └── WebViewEmbedSniffer.kt
│       │       │   ├── remoteconfig/         # Remote JSON parser & live override manager
│       │       │   ├── repository/           # Feed cache, region filter, preferences, backup & subtitles
│       │       │   └── update/               # OtaUpdateManager, ApkSecurityVerifier & WorkManager sync
│       │       ├── streaming/
│       │       │   ├── cast/                 # ZenithCastManager
│       │       │   ├── diagnostics/          # Playback telemetry & diagnostic events
│       │       │   ├── download/             # HlsDownloadEngine, HlsMuxerHelper, StreamSizeProber, Service
│       │       │   ├── engine/               # HybridStreamingEngine & StreamFastArbiter
│       │       │   ├── model/                # Unified StreamItem & media domain models
│       │       │   ├── player/               # NativePlayerEngine, Matroska/Range sources, label formatters
│       │       │   └── subtitles/            # DualSubtitleManager, VTT/SRT parser & ML Kit translator
│       │       └── ui/
│       │           ├── common/               # Liquid Glass, AmbientPosterBackdrop, ScrollAnimations, Toasts
│       │           ├── screens/
│       │           │   ├── category/         # Category & genre drill-down views
│       │           │   ├── details/          # Movie, TV Show, Provider Details & Cast views
│       │           │   ├── downloads/        # Queue & offline library management
│       │           │   ├── home/             # Hero carousel, AI "For You" rows, OTT switch, search
│       │           │   ├── main/             # FloatingGlassBottomBar & top-level navigation host
│       │           │   ├── movies/           # Paginated movie catalog browser
│       │           │   ├── player/           # Custom seekbars, gestures, dual sub & track dialogs
│       │           │   ├── settings/         # Categorized animated Settings hub & diagnostics tools
│       │           │   └── tvshows/          # Paginated TV series catalog browser
│       │           └── theme/                # Material You accent resolver, dark palette & typography
│       └── test/java/com/oam/zenithmovies/   # 255 JVM unit tests (AI, DNS, providers, player, OTA, UI)
├── build.gradle.kts                          # Root Gradle build configuration
├── gradle.properties                         # JVM & Android Gradle flags
├── settings.gradle.kts                       # Gradle module inclusion (`:app`)
├── version.properties                        # Authoritative VERSION_CODE & VERSION_NAME source
├── remote-config.json                        # Remote provider endpoints & UI theme overrides
├── update.json                               # Authoritative OTA manifest (versionCode, sha256, apkUrl)
├── RELEASE_NOTES.md                          # Versioned changelog consumed by GitHub Releases
├── keystore.properties.example               # Template for local release APK signing
└── local.properties.example                  # Template for local SDK & TMDB_API_KEY configuration
```

---

## Provider & Extractor Ecosystem

Zenith Movies separates **Metadata Discovery** (TMDB + curated OTT feeds) from **Stream Resolution**. Providers execute concurrently through `StreamFastArbiter` and are user-orderable or toggleable in *Settings -> Stream Providers & Priority*:

<details>
<summary><strong>View Active Stream Providers & Capabilities (17 Built-in Sources)</strong></summary>

| Provider ID | Display Name | Delivery & Capabilities |
| :--- | :--- | :--- |
| `vidvault` | **VidVault** | Direct Cloudflare Workers MKV/MP4 CDN (1080p / 720p + size metadata) |
| `freekz` | **Freekz StreamHub** | Direct MP4 CDN with 4K / 1080p & multi-audio Hindi support |
| `castle` | **Castle** | AES-128-CBC API with 1080p/720p/480p, Hindi/Regional audio & native subs |
| `cinejoy` | **Cinejoy** | Sealed ECDH + AES-GCM 4K & 1080p HLS with native captions |
| `movy` | **Movy** | Cipher API across 17 regional CDN servers with Hindi/Multi dubs & adaptive HLS |
| `netout` | **NetOut** | Multi-audio HLS extractor (Hindi, English, Tamil, Telugu) |
| `bingr` | **Bingr Edge** | Multi-server 4K / 1080p Edge HLS (English & Hindi) |
| `seven_movies` | **7Movies & Cinezo** | 4K Cinezo HLS & Google CDN multi-audio links |
| `arrow_tv` | **ArrowTV VidCine** | Fast HEVC DASH & multi-server backup |
| `dahmer_tv` | **DahmerMovies** | Direct 4K REMUX & 1080p BluRay movies & series |
| `hdhub4u` | **HDHub4u** | Multi-quality cloud mirrors & HubCloud extractor |
| `moviesmod` | **MoviesMod** | Fast Drive & cloud mirror resolver with sitemap fallback |
| `moviebox_web` | **MovieBox Web** | Signed direct web streams & multi-audio series |
| `vidy` | **Vidy (Embed)** | Adaptive HLS mirror supporting 4K / 1080p / 720p / 480p |
| `vidlink` | **VidLink (Embed)** | Adaptive HLS backup sniffer |
| `vidfast` | **VidFast (Embed)** | Adaptive HLS backup sniffer |
| *(Direct Lockers)* | **MoviesDrive** | Direct cloud lockers (CF Storage, Pixeldrain, Gofile) |

</details>

<details>
<summary><strong>View Security, OTA Verification & Network Hardening Checks</strong></summary>

1. **OTA Manifest Validation (`UpdateManifestParser`):** Enforces HTTPS `apkUrl`, valid `versionCode` monotonicity (`manifest.versionCode > installedVersionCode`), and 64-character SHA-256 hex digest.
2. **APK Integrity Verification (`ApkSecurityVerifier`):** Inspects the downloaded `.apk` archive before install to verify SHA-256 match, exact package ID (`com.oam.zenithmovies`), non-downgrade version code, and signing certificate parity against the currently installed build.
3. **DNS-over-HTTPS Hardening (`AntiCensorshipDns`):** Bypasses ISP DNS hijacking cleanly via encrypted DoH endpoints with per-resolver live latency benchmarking.

</details>

---

<p align="center"><strong>Made with ❤️ from Oam</strong></p>
