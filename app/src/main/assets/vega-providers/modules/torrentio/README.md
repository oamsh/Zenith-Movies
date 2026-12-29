# torrentio

## Overview
Stremio/Torrentio provider module (`@vega-version 1.21`) that pairs Cinemeta catalog/metadata discovery with Torrentio addon stream resolution, supporting optional debrid services, resolution/sort filters, P2P magnet fallbacks, and TheIntroDB skip intervals.

## Interface
- `catalog` (`[catalog.js:catalog]`): Cinemeta catalog feeds (`Popular Movies`, `Popular TV Shows`, `Featured Movies`, `Featured TV Shows`).
- `genres` (`[catalog.js:genres]`): Empty genre array (`[]`).
- `getPosts` (`[posts.js:getPosts]`): Fetches catalog metas from `https://cinemeta-catalogs.strem.io${filter}`.
- `getSearchPosts` (`[posts.js:getSearchPosts]`): Searches both series and movie Cinemeta catalogs on `https://v3-cinemeta.strem.io`.
- `getMeta` (`[meta.js:getMeta]`): Loads Cinemeta metadata for an IMDb `tt...` ID, filters unreleased episodes, enriches episodes with Cinemeta thumbnails/descriptions and TheIntroDB skip intervals, and encodes JSON stream payloads.
- `getStream` (`[stream.js:getStream]`): Queries a Torrentio instance (`${baseUrl}/${options}stream/${type}/${imdbId}...json`), parses torrent/debrid stream metadata, filters by resolution, and attaches skip timings.
- `getSettingsSchema` (`[settings.js:getSettingsSchema]`): Exposes `debridService`, `debridApiKey`, `qualityFilter`, `sortBy`, `customInstanceUrl`, `includeP2PFallback`, and `torrentio_skipTimings`.
- Subdirectories: None.

## Invariants
- `[posts.js:getSearchPosts]` returns `[]` when `page > 1`.
- When `providerValue === "autoEmbed"` with an IMDb `tt...` ID and `movie`/`series` type, `[posts.js:getPosts]` rewrites card images to `postersplus.slokker.cc` with `aspectRatio: 16/9`.
- `[meta.js:getRequest]` requires an IMDb ID (`tt\d+`) in `link` and throws if absent; `[meta.js:getMeta]` skips series episodes whose `released`/`firstAired` date is in the future (`releaseTime > now`).
- `[meta.js:createPayload]` serializes stream links as JSON (`{ title, imdbId, season, episode, type, tmdbId, year }`), and `[stream.js:getStream]` returns `[]` if `imdbId` does not start with `"tt"`.
- `[stream.js:getStream]` marks magnet URLs (`link.startsWith("magnet:")`) as `type: "torrent"` and HTTP URLs as `type: "mp4"`, applies client-side resolution filtering (`isQualityAllowed`) matching `qualityFilter`, and defaults `baseUrl` to `https://torrentio.strem.fun`.
- `[meta.js:getMeta]` and `[stream.js:getStream]` only query TheIntroDB when `torrentio_skipTimings` is unset or truthy (`null == skipTimings || skipTimings`).

## Side Effects
- HTTP requests via `providerContext.axios` to `https://cinemeta-catalogs.strem.io`, `https://v3-cinemeta.strem.io`, `https://api.themoviedb.org`, `https://api.theintrodb.org`, and the configured Torrentio instance (`https://torrentio.strem.fun` or `customInstanceUrl`), plus image URLs targeting `https://postersplus.slokker.cc` when `providerValue === "autoEmbed"`.
- Reads `"torrentio_skipTimings"`, `"customInstanceUrl"` / `"torrentio_customInstanceUrl"`, `"debridService"` / `"torrentio_debridService"`, `"debridApiKey"` / `"torrentio_debridApiKey"`, `"qualityFilter"` / `"torrentio_qualityFilter"`, `"sortBy"` / `"torrentio_sortBy"`, and `"includeP2PFallback"` / `"torrentio_includeP2PFallback"` from `providerContext.kvStore`.
- Mutates global caches on `providerGlobal` / `globalThis` (`__vegaCinemetaCache__`, `__vegaTheIntroDbCache__`).

## Verification
- Run: `./gradlew testDebugUnitTest`
