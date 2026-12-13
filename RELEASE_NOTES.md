### What's New
- **Content Provider Switcher (42 Providers + Unified Mode)**: Browse and stream strictly from any individual catalog provider with search and Global / India / English / Anime filters, or use `All Providers (Default)` for Zenith's unified TMDB catalog with regional discovery.
- **Liquid Glass UI System-Wide**: Upgraded Settings popups, OTA update modals, the player connecting screen (blurred artwork backdrop + live search status), and all in-app toast notifications to frosted Liquid Glass blur & refraction.
- **Seamless Instant Quality Hot-Swap**: Dual-player preparation in ExoPlayer pre-buffers selected quality streams and hot-swaps smoothly without interrupting active playback.
- **Smart Server Labels & Provider Preferences**: Clear server labels showing audio language, source provider, and media format, plus new Settings to **Hide Bad Qualities** (360p/480p/CAM) and customize **Stream Providers & Priority**.
- **External Player Launch & Detailed Error Recovery**: Added one-tap external player support (VLC / MX Player) forwarding headers & cookies, alongside clear playback error cards.
- **Automatic Startup OTA Update Checks**: Automatically checks for updates on every app launch — displaying a frosted glass toast (`No update available` / `Check for update failed`) or launching the Liquid Glass update downloader when a new build is available.

### What's Fixed
- **MovieBox Web & Stream Extraction**: Fixed MovieBox Web `X-Play-Fingerprint` request signing and improved multi-provider stream discovery, parallel probing speed, and HTTP range resilience.
- **Cloudflare WAF & Anti-Censorship DNS**: Added an automated Cloudflare clearance cookie bridge and strengthened DoH / NAT64 / retry handling across mirror servers.
- **MKV Seeking & Stall Watchdog**: Fixed chained Matroska seeking edge cases and improved stall recovery during playback.
- **UI & Stability Cleanup**: Removed Streaming Diagnostics clutter from Settings and Player menus, cleaned up loading/error copy, and unified toast notifications across every screen.
