### What's New (v1.1.4)
- **Watch Together (Synced Watch Parties)**:
  - Host or join real-time synced movie & TV watch parties using a shareable 6-character room code (`XXX-XXX`), supporting deep links, synced Play/Pause/Seek, automatic title switching when the host starts another movie or episode, automatic teardown when ended, and an inline live chat drawer with quick emoji reactions.
- **Dedicated Live TV Tab**:
  - Added a **Live TV** tab to the bottom navigation bar with country selection, instant channel search, category filtering (Sports, Entertainment, expanded News channels, Movies, Kids, Music, and more), ClearKey DRM playback, and full **Zenith ExoPlayer** integration inheriting all player gestures and track controls.
- **Zenith Assistant (Smart Movie & TV Discovery)**:
  - Accessible from the Home screen's new 3-dot Liquid Glass menu: search movies and series naturally by genre, mood, country, release year/decade, actor, director, exclusions, and conversational follow-ups (*"show more of him"*, *"only after 2020"*).
- **Live "X-Ray" Cast Drawer & Actor Filmography**:
  - Landscape ExoPlayer pause overlay / **X-Ray** frosted glass sheet showing cast, characters, director, finish-time estimate, and 1-tap **Actor Filmography** browsing.
- **Selectable Navigation Bar Styles & Morphing Glass Menus**:
  - Added **6 Navigation Bar styles** under *Settings → Appearance & Behavior → Navigation Bar Style* with live animated previews: **Liquid Glass Dock** *(Default)*, **Aurora Capsule**, **Spatial Glass Tiles**, **Spotlight Beam**, **Orbital Halo**, and **Classic Material** — plus full backup/restore support.
  - Added smooth circle-to-card morphing **3-dot Liquid Glass menus** on Home (*Watch Together*, *Zenith Assistant*) and Details (*Download*, *Watch Together*).
- **Redesigned Categorized Settings Experience**:
  - Reorganized every Settings screen into clearly labeled sections where each control sits in its own rounded card with tinted icon badges, improved Dark/Light contrast, and clean bottom navigation clearance.
- **New High-Speed Streaming Providers**:
  - Added **VidRock** and **VidPrime** with multi-quality streams and multi-language subtitle tracks, alongside faster metadata & poster pre-warming across Home, Movies, and TV Shows.

### What's Fixed (from v1.1.3)
- **Live TV Incomplete Channel List on App Updates**: Fixed an issue where updating the APK over an existing installation could display only a partial set of cached Live TV channels (e.g., Sports showing only 4–5 channels) by invalidating stale schema caches across app versions and guarding against partial cache writes.
- **Watch Together Stability, Chat UX & Guest Sync Status**: Fixed the host crash when starting a watch party, fixed the `"Joining..."` status banner remaining stuck on guest devices after joining, redesigned the party chat drawer for clearer message visibility, and fixed emoji buttons not inserting into the message input.
- **Streaming & OTT Mirror Reliability**: Improved VidSrc.mov search latency and buffering stability, enhanced DNS/WAF handling, and stabilized OTT Mirror session recovery and fallback behavior.
- **UI & Control Refinements**: Compacted landscape player action pills for cleaner video visibility and improved contrast across animated bottom navigation bar styles over bright poster artwork.
