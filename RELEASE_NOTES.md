### What's New
- **Quick OTT / Default Mode Switch on Home**: Added a floating Liquid Glass quick-switch capsule on Home to toggle instantly between **Default Mode** and **OTT Mode**, synced with scroll auto-hide, a visibility setting under Appearance & Behavior, and a stylish transition aura that automatically disables in Performance Mode.
- **OTT Mode & Unified Live Catalogs**: Stream across dedicated OTT Mirror catalog rows with live **All OTT / Netflix / Prime Video / Disney+** filtering, high-resolution posters, official title logos, clean separation of Movies and TV Shows tabs, and instant cached feed loading.
- **Watch History in OTT Mode**: Full **Continue Watching** history, episode progress tracking, and Resume / Start Over support inside OTT Mode.
- **Categorized Settings Hub with Animated Icons**: Reorganized Settings into sleek glass category cards featuring micro-animated icons, live summaries, and dedicated sub-pages.
- **Custom Seekbars, Material You & Performance Mode**: Added 6 selectable player seekbar styles, dynamic Material You wallpaper accents (supporting Stock Android, HyperOS, OxygenOS, OriginOS & One UI) plus a custom color picker, a Liquid Glass toggle, and a dedicated low-end **Performance Mode**.
- **Pro Downloader & Cinema Frame-Rate Matching**: Added pre-download size probing, multi-audio & subtitle HLS muxing, Wi-Fi-only download queuing with auto-resume (`Waiting for Wi-Fi`), details-screen stream pre-warming, and automatic display refresh-rate matching during playback.

### What's Fixed
- **Instant Playback Startup**: Eliminated 30–35 second connecting screen stalls by moving OTT session handshakes to non-blocking background pre-warming.
- **Fixed 1080p Quality & OTT Subtitles**: Fixed cookie preservation, IPv4 DNS pinning, master playlist audio-only filtering, and subtitle playback errors across adaptive HLS streams.
- **Fixed OTT Episodes Sheet & Browse Pagination**: Reliable full-season episode listing in the player Episodes drawer, preserved browse pagination when returning from details, smooth top-of-page loads, and accurate movie/series titles.
- **Consistent Accent & Remote Server Config**: Propagated custom/Material You accent colors across all Player controls and seekbars, and configured remote mirror updates (`remote-config.json`) across Default and OTT modes so server changes roll out without needing a new APK.
