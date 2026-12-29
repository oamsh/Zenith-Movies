# gokuHD

## Overview
GokuHD provider module (`@vega-provider gokuHD`, `@vega-version 1.7`) for WordPress anime/series/movie browsing, Pingora search with WordPress POST fallback, episode scraping with Cinemeta/TheIntroDB enrichment, and VegaDrive/HubCloud/FastDL/Filepress stream extraction.

## Interface
- `catalog.js:catalog` - Static array of five categories (`Latest`, `Series`, `Movies`, `Ongoing`, `Trending`).
- `catalog.js:genres` - Static array of seven genre filters under `genres/*`.
- `posts.js:getPosts` - Fetches WordPress listing pages and parses `article` elements.
- `posts.js:getSearchPosts` - Queries `https://search.pingora.fyi/collections/post/documents/search` first, falling back to a `POST` form search (`s`, `post_type=post`).
- `meta.js:getMeta` - Scrapes metadata and `wp-btn`/`download-btn` links, filtering out series batch/zip links and external aggregator domains.
- `episodes.js:getEpisodes` - Parses episode headings and `vcloud`/`hubcloud`/`vegadrive`/`fastdl` links, enriching with Cinemeta episode metadata and TheIntroDB skip intervals.
- `stream.js:getStream` - Exported as `getStream2`; fast-paths `fastdl` `reurl` extraction and otherwise delegates to `getStream` (VegaDrive, HubCloud, G-Direct/FastDL, Filepress).

## Invariants
- Base URL resolution reads key `"gokuHD"` from `urls.json` in `posts.js` and `meta.js`.
- `episodes.js:getEpisodes` removes `.unili-content,.code-block-1` blocks before scanning episode headings and JSON-encodes dual `hubcloud` + `vegadrive` episode links (`{"hubcloud":..., "vegadrive":...}`).
- `episodes.js:getEpisodes` and `stream.js:getStream` read Vega-namespaced `kvStore` keys (`vega_quickDownload`, `vega_skipTimings`, `vega_preferredDownloadServer`) and wrap failures under provider label `"Vega"`.

## Side Effects
- Network calls: Fetches `urls.json` (`fetch`), GokuHD pages, `search.pingora.fyi`, Cinemeta, TMDB external IDs, TheIntroDB, VegaDrive (and `buzzheavier`, `pixeldrain`, `gofile`, `transfer.it` via `g.api.mega.co.nz`), HubCloud, FastDL, and Filepress (`/api/file/downlaod/`, `/api/file/downlaod2/`).
- Interactive verification: Invokes `providerContext.openWebView` on HubCloud HTTP 403 WAF responses.
- State/Storage mutations: Reads/writes/deletes `providerContext.kvStore` (`vega_quickDownload`, `vega_skipTimings`, `vega_preferredDownloadServer`, `preferredDownloadServer`, `gofile_account_token`), updates module variables (`cachedAccountToken`, `cachedGenerateWT`, `cachedWTTime`), and caches `urls.json`, Cinemeta, and TheIntroDB responses on `providerGlobal || globalThis`.

## Verification
- Run: `./gradlew testDebugUnitTest`
