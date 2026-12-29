# mxplayer

## Overview
Vega provider module (`@vega-provider mxplayer`, `@vega-version 1.3`) that queries MX Player's web APIs and SSR page state (`window.__mxs__`) to browse, search, inspect, and extract HLS/DASH streams for movies and TV shows.

## Interface
- `[catalog.js:catalog]`: Exports 5 catalog filters (`Hindi Movies`, `Telugu Movies`, `Drama Shows`, `Crime Shows`, `Thriller Shows`).
- `[posts.js:getPosts]`: Acquires `UserID` cookie (`[posts.js:getUserID]`) and fetches `https://api.mxplayer.in/v1/web/detail/browseItem`, mapping results via `[posts.js:mapItemToPost]`.
- `[posts.js:getSearchPosts]`: Posts search queries to `https://api.mxplayer.in/v1/web/search/resultv2` and flattens `sections` items via `[posts.js:mapItemToPost]`.
- `[meta.js:getMeta]`: Loads title HTML and `window.__mxs__` state (`[meta.js:loadPage]`, `[meta.js:parseState]`, `[meta.js:entitiesOf]`), falling back to `seo.mxplayer.in` and `[meta.js:videoDetail]` (`api.mxplayer.in/v1/web/detail/video`), and returns season `episodesLink` IDs or a movie `directLinks` entry.
- `[episodes.js:getEpisodes]`: Returns a direct movie entry if `url` starts with `http`; otherwise paginates `api.mxplayer.in/v1/web/detail/tab/tvshowepisodes` via `next` cursor and serializes `{stream, videoHash}` JSON as episode `link`.
- `[stream.js:getStream]`: Parses JSON `{stream}` payloads or calls `[stream.js:videoDetail]` for `mxplayer.in` URLs, extracting HLS (`m3u8`), DASH (`dash`), `mxplay`, and `thirdParty` URLs normalized against `https://d3sgzbosmwirao.cloudfront.net/` (`[stream.js:normalizeUrl]`).

## Invariants
- `[meta.js:pageUrl]`, `[posts.js:pageUrl]`, and `[stream.js:pageUrl]` enforce HTTP(S) URLs on `(^|\.)mxplayer\.in$`.
- `[meta.js:loadPage]` detects geo-block/access-denied HTML responses and falls back to `https://seo.mxplayer.in/v1/api/seo/get-url-details` before throwing.
- `[episodes.js:getEpisodes]` encodes `{stream, videoHash}` as JSON strings consumed directly by `[stream.js:getStream]`.

## Side Effects
- Executes outbound HTTP GET/POST requests via `providerContext.axios` to `https://www.mxplayer.in`, `https://api.mxplayer.in/v1/web`, and `https://seo.mxplayer.in/v1/api/seo/get-url-details`.
- Logs errors via `console.error`.

## Verification
- Run: `./gradlew testDebugUnitTest`
