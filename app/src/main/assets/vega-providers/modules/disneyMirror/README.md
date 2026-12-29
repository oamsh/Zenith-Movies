# disneyMirror

## Overview
NetMirror provider module (`@vega-provider disneyMirror`, `@vega-version 2.4`) targeting Disney+ / Hotstar (`hs` / `dp` OTT prefix) catalogs, metadata, paginated episode lists, HLS playback streams, and session settings.

## Interface
- `catalog.js:catalog` - Static array of four Disney+ / Hotstar tray filter entries (`Hotstar Specials`, `Walt Disney Animation Studios`, `Princesses & Fairy Tales`, `Live Action Movies`).
- `catalog.js:genres` - Empty genre filter array (`[]`).
- `posts.js:getPosts` - Fetches tray items from `/mobile/home?app=1` (with alias matching and search fallback) for a given `filter` and `page`.
- `posts.js:getSearchPosts` - Queries `/mobile/hs/search.php` for a `searchQuery` on page 1.
- `meta.js:getMeta` - Fetches `/mobile/hs/post.php` details and emits season `episodesLink` entries or a movie `directLinks` entry.
- `episodes.js:getEpisodes` - Fetches paginated episode lists from `/mobile/hs/episodes.php` (up to 6 pages).
- `stream.js:getStream` - Resolves `.m3u8` HLS streams and subtitle tracks from `/mobile/hs/playlist.php`, `/mobile/playlist.php`, `/play.php` + `/playlist.php`, NewTV `player.php`, or the fallback `/mobile/hls/{id}.m3u8` path.
- `settings.js:getSettingsSchema` - Returns provider settings descriptors for `t_hash_t` and `baseUrlOverride`.

## Invariants
- Identifiers passed across modules use pipe-delimited strings (`{id}|{prefix}|{encodedTitle}` for posts/movies, `{seasonId}|{seriesId}|{prefix}|{encodedTitle}|{seasonNumber}` for seasons, `{episodeId}|{prefix}|{encodedTitle}|{seasonNum}|{epNum}` for episodes) with `prefix` defaulting to `"hs"`.
- `t_hash_t` tokens containing `::99` or timestamps older than 12 hours (`43200` seconds) are rejected by `usableSessionToken`.
- Base URL resolution prioritizes `baseUrlOverride` in `kvStore`, then cached `netmirror_base_url` (1-hour TTL, `36e5` ms), then `NETMIRROR_DISCOVERY_DOMAINS` `/check.php`, and finally `DEFAULT_NETMIRROR_BASE_URL` (`https://net89.cc`).
- `netMirrorGetStream` filters out placeholder/abuse streams matching `220884` or `"Only Valid Users Allowed"`, sorts descending by resolution, and prioritizes `mp4` when `isDownload` is true.

## Side Effects
- Network calls: Requests discovery endpoints (`check.php`, `checknewtv.php`), NetMirror mobile/web endpoints (`/mobile/home?app=1`, `/mobile/hs/*`, `/play.php`, `/playlist.php`, `/mobile/verify2.php`), NewTV `player.php`, and userver verification URLs via `providerContext.axios`.
- Interactive verification: Invokes `providerContext.openWebView` on Cloudflare challenges (`cf_clearance`) when `allowCloudflarePrompt` is enabled and `signal` is not aborted.
- State/Storage mutations: Reads/writes/deletes `providerContext.kvStore` (`baseUrlOverride`, `netmirror_base_url`, `t_hash_t`, `t_hash_t_data`, `netmirror_cf:{origin}`, `newtv_api_base`), reads cookies via `providerContext.getCookies`, and updates module-level caches/locks (`resolvedBaseUrlCache`, `inFlightBaseUrl`, `siteCfCache`, `cfChallengePromises`, `unlockPromises`, `homeTrayCache`, `inFlightHomeTrays`, `titleCache`).

## Verification
- Run: `./gradlew testDebugUnitTest`
