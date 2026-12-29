# mod

## Overview
Vega provider module (`@vega-provider mod`, `@vega-version 2.14`) for MoviesMod that handles Cloudflare-protected HTML scraping for catalogs, search, metadata, and episode lists, and resolves multi-hop shorteners into HubCloud, GDFlix, Driveseed, and Gofile streams.

## Interface
- `[catalog.js:catalog]`: Exports 4 catalog filters (`Latest`, `Netflix`, `HBO Max`, `Amazon Prime`).
- `[catalog.js:genres]`: Exports 16 OTT platform and movie genre filters (`Apple TV+` through `Sci-Fi`).
- `[posts.js:getPosts]` & `[posts.js:getSearchPosts]`: Fetch and parse `.post-cards article` items from `getBaseUrl("Moviesmod")` via `[posts.js:getPage]` and `[posts.js:posts]`.
- `[meta.js:getMeta]`: Scrapes metadata, IMDb ID, and `h3,h4` download/episode links formatted via `[meta.js:formatSeasonLinks]`.
- `[episodes.js:getEpisodes]`: Unwraps `?url=` redirects (plain or base64), follows up to 3 `<meta http-equiv="refresh">` redirects via `[episodes.js:getPage]`, and extracts `h3,h4` and `a.maxbutton` episode links.
- `[stream.js:getStream]`: Unwraps movie episode links (`[stream.js:modGetEpisodeLinks]`), bypasses `thenaukriadda` (`[stream.js:bypassThenaukriadda]`) and legacy WP HTTP shorteners (`[stream.js:bypassLegacyWpHttp]`), and extracts streams via `[stream.js:hubcloudExtractor]`, `[stream.js:gdflixExtractor]`, or `[stream.js:extractStreamsFromDriveseed]`.

## Invariants
- `[posts.js:getPage]`, `[meta.js:getPage]`, `[episodes.js:getPage]`, and `[stream.js:getPage]` detect Cloudflare challenges (`[posts.js:challenged]`) or 403 responses, cache `cf_clearance` sessions in `providerContext.kvStore` under `"cloudflare:" + origin`, and require `providerContext.openWebView` to complete verification.
- `[meta.js:getBaseUrl]` and `[posts.js:getBaseUrl]` cache `urls.json` on `(providerGlobal || globalThis).__vegaProviderBaseUrlCache__` for `36e5` ms (1 hour).
- `[stream.js:getOrFetchGenerateWT]` executes `https://gofile.io/js/wt.obf.js` via `new Function(...)` with a `108e5` ms cache.
- `[stream.js:getStream]` invokes `[stream.js:throwProviderError]` on unhandled errors (which throws) and returns `[]` if extraction yields no direct media URLs.

## Side Effects
- Performs outbound HTTP requests via `providerContext.axios` and `fetch` to `urls.json`, MoviesMod, `thenaukriadda`, WP shorteners, `driveseed`/`driveleech`/`appdrive`, `gdflix`, `hubcloud`, `api.gofile.io`, and `gofile.io/js/wt.obf.js`.
- Reads/writes/deletes `providerContext.kvStore` entries (`cloudflare:<origin>`, `gofile_account_token`, `MoviesMod_preferredDownloadServer`, `preferredDownloadServer`) and mutates `__vegaProviderBaseUrlCache__` and Gofile module caches.
- Invokes `providerContext.openWebView` when Cloudflare/WAF verification is triggered.

## Verification
- Run: `./gradlew testDebugUnitTest`
