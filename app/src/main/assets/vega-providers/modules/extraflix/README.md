# extraflix

## Overview
ExtraFlix provider module (`@vega-provider extraflix`, `@vega-version 1.0`) for scraping WordPress movie/series listings, querying the JSON search API, parsing quality/episode metadata rows, and traversing LinksHub/HubDrive/HubCloud chains.

## Interface
- `catalog.js:catalog` - Static array of ten categories (`Latest`, `Movies`, `Web Series`, regional movie/series sections, `Amazon Prime Video`, `Netflix`).
- `catalog.js:genres` - Static array of nine genre filters under `/category/genre/*`.
- `posts.js:getPosts` - Fetches WordPress listing/category pages and parses `article.entry-card` / `.entry-card` elements.
- `posts.js:getSearchPosts` - Queries `/api/search.php?q=...&page=...` JSON `hits`.
- `meta.js:getMeta` - Scrapes post metadata, IMDb ID/rating, genres, actors, and `.entry-content` / `a.fasc-button` episode or quality download links.
- `stream.js:getStream` - Recursively traverses LinksHub (`/archives/`, `/view/`), HubDrive (`/file/`), HubCloud (`/drive/`), and direct media URLs into stream entries.

## Invariants
- Base URL resolution requires key `"ExtraFlix"` (exact casing) in `urls.json` and throws via `throwProviderError("ExtraFlix", ...)` if absent.
- `stream.js:resolveUrl` enforces `MAX_DEPTH = 8`, tracks visited URLs in `state.visitedPages`, deduplicates output by `${server}|${link}`, and accepts only `http:`/`https:` URLs.
- `drivehub` `/file/` URLs are treated as gated (`sawGatedHub = true`) and skipped; if no other streams resolve, `getStream` throws an interactive-verification error.

## Side Effects
- Network calls: Fetches `urls.json` (`fetch`), ExtraFlix HTML/JSON endpoints, LinksHub, HubDrive, HubCloud, and Gofile (`api.gofile.io`, `wt.obf.js`) via `providerContext.axios` and `fetch`.
- Interactive verification: Invokes `providerContext.openWebView` on HubCloud HTTP 403 WAF responses.
- State/Storage mutations: Reads/writes/deletes `providerContext.kvStore` (`gofile_account_token`, `extraflix_preferredDownloadServer`, `preferredDownloadServer`), updates module variables (`cachedAccountToken`, `cachedGenerateWT`, `cachedWTTime`), and caches `urls.json` on `(providerGlobal || globalThis).__vegaProviderBaseUrlCache__`.

## Verification
- Run: `./gradlew testDebugUnitTest`
