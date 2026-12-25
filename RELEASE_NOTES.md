### What's New (v1.1.2)
- **Instant Remote Provider Auto-Sync & Update Notifications**:
  - Automatically checks for verified remote provider updates on every app open (`force = true` cold start + 1-minute foreground resume sync) and when tapping **Test** inside *Settings → Streaming & Playback → Stream Providers & Priority* — no manual app data clearing needed.
  - Added dedicated **Provider Updates** system notifications and in-app Liquid Glass toast alerts (for example, **"MovieBox Web Updated"**) whenever a remote provider patch is applied.
- **Improved MovieBox Web Multi-Resolution Recovery**:
  - Restored MovieBox Web H5 guest token authentication, JSON search, and direct download recovery (`720p` / `1080p` MP4s when available), seamlessly merging signed Mobile BFF fallback streams when needed.

### What's Fixed
- **MovieBox Web `1080p` vs `480p` Quality Accuracy**: Fixed an issue where `/low/480p/` and `/low/360p/` streams were mislabeled as `1080p` from catalog resolution strings (`"1080,720,480"`), ensuring accurate quality badges (`480p` / `360p` / `720p` / `1080p`) in the Server & Quality menus and proper provider ranking.
- **Remote Sync Cooldown & Cache Handling**: Eliminated the 6-hour startup sync delay (`60s` resume cooldown + network-forced manifest fetches) and automatically clears stale in-memory stream caches when remote provider modules update.
