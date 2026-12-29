# moviezwap

## Overview
Vega provider module (`@vega-provider moviezwap`, `@vega-version 1.4`) that scrapes MoviezWap HTML pages for regional movie and web series catalogs, metadata, episode download pages, and MP4 stream links.

## Interface
- `[catalog.js:catalog]`: Exports 4 catalog filters (`Telugu Movies`, `Tamil Movies`, `Hollywood Telugu Dubbed`, `Web Series`).
- `[catalog.js:genres]`: Exports an empty genre list (`[]`).
- `[posts.js:getPosts]` & `[posts.js:getSearchPosts]`: Fetch HTML via `fetch` (`[posts.js:posts]`) from `[posts.js:getBaseUrl]` (`"moviezwap"`) and extract `a[href^="/movie/"]` entries.
- `[meta.js:getMeta]`: Scrapes title, thumbnail, plot/IMDb table rows, `download.php`/`dwload.php` direct links, and `/images/play.png` sibling episode links, formatted with `[meta.js:formatSeasonLinks]`.
- `[episodes.js:getEpisodes]`: Fetches episode list HTML via `providerContext.axios` and extracts `download.php?file=` / `dwload.php?file=` links prefixed with `baseUrl`.
- `[stream.js:getStream]`: Fetches download page HTML via `providerContext.axios` and collects `.mp4` links from `a:contains("Fast Download Server")`.

## Invariants
- `[posts.js:getBaseUrl]`, `[meta.js:getBaseUrl]`, and `[episodes.js:getBaseUrl]` resolve `"moviezwap"` from `(providerGlobal || globalThis).__vegaProviderBaseUrlCache__` with a `36e5` ms (1-hour) TTL.
- `[meta.js:getMeta]` and `[episodes.js:getEpisodes]` rewrite `dwload.php` paths to `download.php` and prepend `baseUrl`.
- `[stream.js:getStream]` only emits streams whose `href` contains `.mp4` (case-insensitive) within `"Fast Download Server"` anchors.

## Side Effects
- Performs outbound HTTP GET requests via `fetch` (`urls.json` and `[posts.js:posts]`) and `providerContext.axios` (`[meta.js:getMeta]`, `[episodes.js:getEpisodes]`, `[stream.js:getStream]`).
- Mutates `(providerGlobal || globalThis).__vegaProviderBaseUrlCache__`.

## Verification
- Run: `./gradlew testDebugUnitTest`
