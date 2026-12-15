### What's New
- **Watch Trailer on Movies & TV Shows**: Added a dedicated Watch Trailer action on Movie and TV Show details screens powered by direct YouTube trailer resolution, automatically matching the currently selected TV season.
- **Adaptive Poster Ambient Glow & Blur Reflection**: Added poster-sampled ambient color aura and frosted artwork reflection across Home and Details screens, with **Blur Reflection Only (`Reflection`)** and **`Vivid`** pre-selected by default under Appearance & Behavior.
- **Immersive Sticky Scroll & Scroll Haptics**: Added an optional Immersive Sticky Scroll mode (pins Hero & search bar while feeds scroll smoothly and hides the floating bottom bar during real scroll gestures) plus configurable Scroll Haptics under Haptics & Vibration.
- **Local Backup & Restore**: Replaced cloud/Google Drive sync with a full offline JSON backup & restore system (`Create Backup` / `Restore Backup`) preserving watch progress, server preferences, reliability stats, and all app settings.
- **Clean About Footer**: Updated the Settings About section with version/build details and an animated *"Made with ❤️ By Oam"* footer.

### What's Fixed
- **Accurate Trailer Resolution**: Restricted trailer lookup to YouTube to prevent non-matching short clips and fixed TV series trailer selection to match the active season.
- **Unlimited Catalog Pagination**: Removed the 10-page cap in the Movies and TV Shows tabs so catalog grids load completely to the end of available pages.
- **Smart Scroll & Navigation Behavior**: Fixed the floating bottom bar so taps never trigger auto-hide, restoring it immediately when scrolling stops, and cleaned up theme settings for consistent dark mode rendering.
- **Backup & Permission Cleanup**: Removed Google Drive dependencies, the `GET_ACCOUNTS` permission, and unused cloud key config for a leaner, privacy-first build.
