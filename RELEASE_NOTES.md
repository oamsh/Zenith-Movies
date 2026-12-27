### What's New (v1.1.3)
- **Inline Portrait Player & Seamless Fullscreen Transition**:
  - Tapping **Play** on movie and TV show details now launches a smooth inline portrait player right inside the hero card with Play/Pause, ±10s skip, seekbar with live timestamps, close button, and an inline fullscreen landscape toggle.
  - Smoothly hides Resume/Start Over/Trailer buttons and poster reflections during inline playback, then restores them cleanly on exit.
  - Preserves live playback state and timestamp seamlessly when switching between portrait and fullscreen landscape without reloading.
- **New High-Speed Multi-Quality Streaming Providers**:
  - Added **VidRift**, **CineSrc**, **BingeAPI**, **VidSrc.mov**, **FMovies**, and **ZxcStream** for movies and TV series with 4K/1080p/720p/480p quality discovery, multi-audio track selection, and multi-language subtitles.
  - Added **HDHub4u** for both streaming and dedicated multi-quality direct downloads (with per-title caching and a **Fallback** toggle inside the Download dialog to load alternate providers on demand).
- **Light Mode, Liquid Glass Presets & UI Overhaul**:
  - Added **Auto / Dark / Light** theme mode in Settings with redesigned Light Mode styling, blur support, and readable surfaces across Home, Details, Downloads, Search, Settings, and Player menus.
  - Added adjustable **Blur Intensity** and **Glass Opacity** sliders plus curated visual presets for both Dark and Light modes.
  - Added a **Long-Press Poster Quick Menu** (Liquid Glass sheet with *Play Immediately*, *Download*, *View Details*, and *Remove from Continue Watching*).
  - Updated bottom navigation bar icons with colorful filled pill icons, modernized Settings icons, applied matching rounded container styling to the Player in Dark Mode, and introduced the custom orbital buffering animation (**ZenithBufferingIndicator**).
- **Redesigned Downloads & Storage Management**:
  - Added a segmented **Internal Storage** card on the **Downloads** tab displaying accurate total, consumed, Zenith download allocation (physical disk blocks), and available space.
  - Redesigned the **Download Video** dialog and **Active Download** cards with compact spacing, multi-audio/size badges, mirror health probing, and automatic mirror failover.
  - Added automatic startup cache maintenance (capping WebView HTTP cache, crash dumps, subtitle/diagnostics temp folders, and image disk cache) plus a live cached-size readout and full clear action in *Settings → Downloads & Storage*.

### What's Fixed
- **Material You Dynamic Accent on Custom ROMs**: Fixed wallpaper dynamic color extraction failing on custom Android skins such as HyperOS and OEM ROMs.
- **"Because You Watched" Recommendation Shelf Freeze**: Fixed `"Because you watched"` staying stuck on older titles by tracking watch-anchored signals from inline portrait playback, prioritizing recent watches over stale accumulated weights, and preserving original timestamps during background enrichment.
- **Player Controls & Playback Reliability**:
  - Fixed the player **Resize** control (`Fit` / `Fill` / `Zoom`) so changing aspect ratio updates the video surface immediately.
  - Fixed crashes when opening quality, audio, or subtitle sheets from the inline portrait player.
  - Fixed **Resume** starting from `00:00` in inline portrait mode instead of jumping to saved watch progress.
  - Fixed video surface freeze (audio continuing with frozen video) when switching servers mid-playback.
- **Provider & Stream Stability Fixes**:
  - Filtered short notice/promo clips and improved session recovery in **Freekz StreamHub** and **MovieBox Web**.
  - Improved multi-server extraction, rate-limit handling, and faster stream probing across **CineSrc**, **BingeAPI**, **VidRift**, and **ZxcStream**.
