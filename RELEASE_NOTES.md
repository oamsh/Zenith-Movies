### What's New (v1.1.0)
- **On-Device AI Suite (Zero External APIs)**:
  - **"For You" Recommendation & Mood Engine**: Instant on-device mood pills, regional/language & media-type affinity, and smart **"Because You Watched"** rows across both Movies and TV Series (with a Settings toggle).
  - **Self-Learning Server Auto-Picker**: Multi-armed bandit RL (`StreamBanditPicker`) silently learns server latency, reliability, and buffering per network (Wi-Fi vs. Mobile Data) to prioritize the fastest stream automatically.
  - **Real-Time GPU Video Sharpening & Cinema Ambilight Glow**: Adaptive CAS-style GPU sharpening and live border-sampled Cinema Ambilight glow in the player, with dedicated **AI Enhance** controls.
- **New High-Speed Streaming Providers**: Added **VidVault** (direct MKV/MP4 Cloudflare Workers CDN), **Freekz StreamHub**, **Castle**, **Cinejoy**, **Movy**, **Bingr**, **SevenMovies**, **ArrowTV**, **DahmerTV**, and **NetOut**, plus restored multi-resolution **Vidy** (4K/1080p/720p/480p).
- **Provider Health Inspector & Live DoH Speed Test**: Added a **Test** diagnostics tool inside *Settings → Stream Providers & Priority* (`HEALTHY` / `DEGRADED` / `OFFLINE` badges + CDN latency probes) and a live **Test Speed** benchmark inside the DNS-over-HTTPS (DoH) selector.
- **Artist & Genre Search**: Search by actor, director, artist name, or genre in Default Mode.
- **Hero, Scroll & Details Visual Upgrades**: Fixed-frame Hero crossfades with elastic indicator dots, GPU-accelerated selectable scroll animations (disabled automatically in Performance Mode), scroll-driven Details poster fade/parallax, 5-second dynamic multi-poster cycling on Details screens, and the official red YouTube icon on **Watch Trailer**.

### What's Fixed
- **Smart Hybrid Subtitles & Selection Sync**: Defaults to original server/local subtitles with on-demand online subtitle lookup, fixes track selection persistence (no longer resetting to Disabled), keeps Subtitle Sync controls accessible, and filters thumbnail VTT tracks.
- **Player Resize & Upgrade Crash Fixes**: Fixed Fit/Fill/Zoom screen size modes when Cinema Ambilight is active, and resolved an app startup crash when updating over an existing installation.
- **Provider Reliability & DNS Fixes**: Fixed Freekz StreamHub extraction & DNS reachability ranking, MoviesMod canonical redirect + sitemap fallback, ArrowTV active endpoints, NetOut fallback probes, Vidy 403/DNS alignment, and AdGuard DoH endpoint; removed obsolete VixSrc, CineSrc, VidSrc, and Kurage providers.
