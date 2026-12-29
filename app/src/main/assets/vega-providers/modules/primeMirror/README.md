# primeMirror

## Overview
NetMirror-backed provider module (`@vega-version 2.12`) for Prime Video catalog browsing, search, metadata, episode listing, HLS stream extraction, and session settings. Each entry point delegates to the shared NetMirror mobile API flow using `prefix: "pv"` (`ott=pv`).

## Interface
- `catalog` (`[catalog.js:catalog]`): Static catalog trays (`Featured Originals: Movies`, `Featured Originals: Series`, `Drama TV`, `Comedy Series`).
- `genres` (`[catalog.js:genres]`): Empty genre array (`[]`).
- `getPosts` (`[posts.js:getPosts]`): Fetches Prime tray listings from `/mobile/home?app=1` (with `/mobile/search.php` fallback) via `[posts.js:netMirrorGetPosts]`.
- `getSearchPosts` (`[posts.js:getSearchPosts]`): Searches Prime titles via `/mobile/search.php` using `[posts.js:netMirrorSearch]`.
- `getMeta` (`[meta.js:getMeta]`): Retrieves metadata, `poster`, cast, tags, seasons, or movie links from `/mobile/pv/post.php` via `[meta.js:netMirrorGetMeta]`.
- `getEpisodes` (`[episodes.js:getEpisodes]`): Paginates season episodes from `/mobile/pv/episodes.php` via `[episodes.js:netMirrorGetEpisodes]`.
- `getStream` (`[stream.js:getStream]`): Resolves HLS `.m3u8` streams and subtitle tracks from `/mobile/pv/playlist.php`, `/mobile/playlist.php`, `/play.php` + `/playlist.php`, NewTV `player.php`, or `/mobile/hls/${id}.m3u8` via `[stream.js:netMirrorGetStream]`.
- `getSettingsSchema` (`[settings.js:getSettingsSchema]`): Exposes `t_hash_t` and `baseUrlOverride` text settings.
- Subdirectories: None.

## Invariants
- All entry points fix `prefix: "pv"`, setting `ott=pv` (`[posts.js:getNetMirrorCookie]`, `[meta.js:getNetMirrorCookie]`, `[episodes.js:getNetMirrorCookie]`, `[stream.js:getNetMirrorCookie]`), `Ott: "pv"` and `serverName: "Prime Video"` (`[stream.js:netMirrorGetStream]`), `aspectRatio: 16/9` on catalog cards (`[posts.js:netMirrorGetPosts]`, `[posts.js:netMirrorSearch]`), and `imgcdn.kim/pv/...` poster URLs (`[meta.js:getPosterUrl]`, `[meta.js:netMirrorGetMeta]`).
- Links preserve the pipe-delimited encoding `${id}|pv|${encodeURIComponent(title)}` for items (`[posts.js:netMirrorGetPosts]`, `[posts.js:netMirrorSearch]`), `${s.id}|${id}|pv|${encodeURIComponent(title)}|${sNum}` for seasons (`[meta.js:netMirrorGetMeta]`), and `${id}|pv|${encodeURIComponent(seriesTitle)}|${sNum}|${epNum}` for episodes (`[episodes.js:netMirrorGetEpisodes]`).
- `[episodes.js:netMirrorGetEpisodes]` caps pagination at `page <= 6` and emits a fallback `Episode 1` entry if no episodes are returned.
- `[posts.js:netMirrorGetPosts]` and `[posts.js:netMirrorSearch]` return `[]` whenever `page > 1`.
- `[stream.js:usableSessionToken]` rejects tokens containing `"::99"` or whose 10-digit Unix timestamp (`split("::")[2]`) is `>= 43200` seconds (12 hours) old; `[stream.js:BASE_URL_CACHE_TTL_MS]` is `36e5` (1 hour) and `[stream.js:CF_SESSION_TTL_MS]` is `432e5` (12 hours).
- `[stream.js:netMirrorGetStream]` strips placeholder/abuse streams containing `"220884"` and sorts `mp4` first when `isDownload` is true, then descending by numeric `quality`.

## Side Effects
- HTTP requests via `providerContext.axios` to `[stream.js:NETMIRROR_DISCOVERY_DOMAINS]` (`/check.php`, `/checknewtv.php`), NetMirror mirror origins (`/mobile/home?app=1`, `/mobile/pv/post.php`, `/mobile/pv/search.php`, `/mobile/pv/episodes.php`, `/mobile/pv/playlist.php`, `/mobile/playlist.php`, `/play.php`, `/playlist.php`, `/mobile/verify2.php`, `/mobile/hls/*.m3u8`), `imgcdn.kim` poster assets (`[meta.js:getPosterUrl]`), `userver` verification URLs (`[stream.js:triggerNetMirrorUserver]`), and NewTV player endpoints (`[stream.js:resolveNewTvApiBase]`).
- Interactive Cloudflare/ad-verification WebView prompts via `providerContext.openWebView` (`[stream.js:solveSiteCloudflare]`, `[stream.js:triggerNetMirrorUserver]`).
- Reads, writes, and deletes `"baseUrlOverride"`, `"netmirror_base_url"`, `"t_hash_t"`, `"t_hash_t_data"`, `"netmirror_cf:<origin>"`, and `"newtv_api_base"` in `providerContext.kvStore`.
- Reads site cookies via `providerContext.getCookies` (`[stream.js:readJarSessionToken]`, `[stream.js:buildStreamPlaybackHeaders]`).
- Mutates module-scoped caches and in-flight maps (`[posts.js:homeTrayCache]`, `[posts.js:inFlightHomeTrays]`, `[posts.js:titleCache]`, `[stream.js:titleCache]`, `[stream.js:resolvedBaseUrlCache]`, `[stream.js:inFlightBaseUrl]`, `[stream.js:siteCfCache]`, `[stream.js:cfChallengePromises]`, `[stream.js:unlockPromises]`).

## Verification
- Run: `./gradlew testDebugUnitTest`
