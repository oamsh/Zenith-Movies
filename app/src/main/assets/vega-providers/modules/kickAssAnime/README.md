# kickAssAnime

## Overview
Vega provider module (`@vega-provider kickAssAnime`, `@vega-version 1.6`) that integrates with `https://kaa.lt` to browse anime catalogs and genres, search shows, load multi-language episode metadata, and extract HLS/DASH/MP4 video streams and subtitles.

## Interface
- `[catalog.js:catalog]`: Exports 6 catalog filters (`/api/show/trending`, `/api/show/popular`, `/api/show/recent?type=sub|dub|chinese`, `/api/anime`).
- `[catalog.js:genres]`: Exports 19 genre filters (`Action` through `Thriller`).
- `[posts.js:getPosts]`: Fetches paginated catalog or genre-filtered listings from `https://kaa.lt` and maps poster URLs via `[posts.js:formatPoster]`.
- `[posts.js:getSearchPosts]`: Posts search queries to `https://kaa.lt/api/fsearch` and returns mapped post items.
- `[meta.js:getMeta]`: Fetches show info (`/api/show/${slug}`), available languages (`/api/show/${slug}/language`), and paginated episodes (`/api/show/${slug}/episodes`), grouping links by language (`[meta.js:getLangLabel]`, `[meta.js:formatPoster]`, `[meta.js:formatThumbnail]`).
- `[stream.js:getStream]`: Fetches episode servers, rewrites `/cat-player/vast` to `/cat-player/player`, extracts HLS master/variant playlists (`#EXT-X-STREAM-INF`), DASH manifests, MP4 sources, and subtitle tracks (`[stream.js:fixUrl]`).

## Invariants
- `[meta.js:getMeta]`, `[posts.js:getPosts]`, `[posts.js:getSearchPosts]`, and `[stream.js:getStream]` require `providerContext.axios` and target hardcoded `BASE_URL` (`https://kaa.lt`).
- `[meta.js:getMeta]` skips non-`ja-JP` language tracks if probing the first episode yields no `servers`, and serializes episode `link` values as JSON (`{slug, epSlug, epNum, lang}`) for `[stream.js:getStream]`.
- `[posts.js:getPosts]` base64-encodes genre filters via `btoa(JSON.stringify({genres:[filter]}))`.
- `[stream.js:getStream]` falls back to `ja-JP` episodes when a non-`ja-JP` episode has zero servers, and proxies subtitle URLs through `https://fetch.1proxy.workers.dev/fetch`.

## Side Effects
- `[posts.js:getPosts]`, `[posts.js:getSearchPosts]`, `[meta.js:getMeta]`, and `[stream.js:getStream]` issue outbound HTTP GET and POST requests via `providerContext.axios` to `https://kaa.lt` and embedded player/manifest endpoints.

## Verification
- Run: `./gradlew testDebugUnitTest`
