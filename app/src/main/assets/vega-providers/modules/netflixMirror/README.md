# netflixMirror

## Overview
NetMirror-backed provider module (`@vega-version 2.13`) that exposes Netflix-catalog browsing, search, series/movie metadata, paginated episode lists, HLS stream extraction, and session configuration. Each entry point wraps the shared NetMirror mobile API client with an empty `prefix` (`ott=nf`).

## Interface
- `catalog` (`[catalog.js:catalog]`): Static catalog trays (`Only on Netflix`, `New on Netflix`, `Blockbuster Movies`, `US TV Shows Dubbed in Hindi`).
- `genres` (`[catalog.js:genres]`): Empty genre array (`[]`).
- `getPosts` (`[posts.js:getPosts]`): Fetches home trays from `/mobile/home?app=1` (or falls back to `/mobile/search.php`) via `[posts.js:netMirrorGetPosts]`.
- `getSearchPosts` (`[posts.js:getSearchPosts]`): Searches titles via `/mobile/search.php` using `[posts.js:netMirrorSearch]`.
- `getMeta` (`[meta.js:getMeta]`): Retrieves title details, cast, tags, seasons, or direct movie links from `/mobile/post.php` via `[meta.js:netMirrorGetMeta]`.
- `getEpisodes` (`[episodes.js:getEpisodes]`): Paginates season episodes from `/mobile/episodes.php` via `[episodes.js:netMirrorGetEpisodes]`.
- `getStream` (`[stream.js:getStream]`): Resolves HLS `.m3u8` streams and subtitle tracks from `/mobile/playlist.php`, `/play.php` + `/playlist.php`, NewTV `player.php`, or `/mobile/hls/${id}.m3u8` via `[stream.js:netMirrorGetStream]`.
- `getSettingsSchema` (`[settings.js:getSettingsSchema]`): Exposes `t_hash_t` and `baseUrlOverride` text settings.
- Subdirectories: None.

## Invariants
- All entry points pass `prefix: ""`, mapping the `ott` cookie to `"nf"` (`[posts.js:getNetMirrorCookie]`, `[meta.js:getNetMirrorCookie]`, `[episodes.js:getNetMirrorCookie]`, `[stream.js:getNetMirrorCookie]`) and `serverName` to `"Netflix"` (`[stream.js:netMirrorGetStream]`).
- Catalog and search links must preserve the pipe-delimited format `${id}|${prefix}|${encodeURIComponent(title)}` (`[posts.js:netMirrorGetPosts]`, `[posts.js:netMirrorSearch]`); season `episodesLink` values use `${s.id}|${id}|${prefix}|${encodeURIComponent(title)}|${sNum}` (`[meta.js:netMirrorGetMeta]`); episode links use `${id}|${prefix}|${encodeURIComponent(seriesTitle)}|${sNum}|${epNum}` (`[episodes.js:netMirrorGetEpisodes]`).
- `[episodes.js:netMirrorGetEpisodes]` caps pagination at `page <= 6` and synthesizes a fallback `Episode 1` entry if no episodes are returned.
- `[posts.js:netMirrorGetPosts]` and `[posts.js:netMirrorSearch]` return `[]` whenever `page > 1`.
- `[stream.js:usableSessionToken]` rejects tokens containing `"::99"` or whose 10-digit Unix timestamp (`split("::")[2]`) is `>= 43200` seconds (12 hours) old; `[stream.js:BASE_URL_CACHE_TTL_MS]` is `36e5` (1 hour) and `[stream.js:CF_SESSION_TTL_MS]` is `432e5` (12 hours).
- `[stream.js:netMirrorGetStream]` filters out placeholder/abuse streams containing `"220884"` and sorts `mp4` streams first when `isDownload` is true, then descending by numeric `quality`.

## Side Effects
- HTTP requests via `providerContext.axios` to `[stream.js:NETMIRROR_DISCOVERY_DOMAINS]` (`/check.php`, `/checknewtv.php`), NetMirror mirror origins (`/mobile/home?app=1`, `/mobile/post.php`, `/mobile/search.php`, `/mobile/episodes.php`, `/mobile/playlist.php`, `/play.php`, `/playlist.php`, `/mobile/verify2.php`, `/mobile/hls/*.m3u8`), `imgcdn.kim` poster assets (`[meta.js:getPosterUrl]`), `userver` ad-verification URLs (`[stream.js:triggerNetMirrorUserver]`), and NewTV player endpoints (`[stream.js:resolveNewTvApiBase]`).
- Interactive Cloudflare/ad-verification WebView prompts via `providerContext.openWebView` (`[stream.js:solveSiteCloudflare]`, `[stream.js:triggerNetMirrorUserver]`).
- Reads, writes, and deletes `"baseUrlOverride"`, `"netmirror_base_url"`, `"t_hash_t"`, `"t_hash_t_data"`, `"netmirror_cf:<origin>"`, and `"newtv_api_base"` in `providerContext.kvStore`.
- Reads site cookies via `providerContext.getCookies` (`[stream.js:readJarSessionToken]`, `[stream.js:buildStreamPlaybackHeaders]`).
- Mutates module-scoped caches and in-flight maps (`[posts.js:homeTrayCache]`, `[posts.js:inFlightHomeTrays]`, `[posts.js:titleCache]`, `[stream.js:titleCache]`, `[stream.js:resolvedBaseUrlCache]`, `[stream.js:inFlightBaseUrl]`, `[stream.js:siteCfCache]`, `[stream.js:cfChallengePromises]`, `[stream.js:unlockPromises]`).

## Verification
- Run: `./gradlew testDebugUnitTest`
