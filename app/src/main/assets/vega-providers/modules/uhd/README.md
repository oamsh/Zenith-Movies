# uhd

## Overview
UHDMovies provider module (`@vega-version 2.2`) for browsing 4K/HD catalogs and genres, scraping release metadata via Cloudflare-aware HTTP/WebView fetching, and resolving streams through `thenaukriadda` shortlink bypasses and HubCloud/GDFlix/DriveSeed extractors.

## Interface
- `catalog` (`[catalog.js:catalog]`): Catalog tabs (`Latest`, `Web Series`, `Movies`, `4K HDR`).
- `genres` (`[catalog.js:genres]`): Quality/audio category filters (`4K HEVC`, `HD 10bit`, `English Movies`, `Dual Audio`).
- `getPosts` (`[posts.js:getPosts]`): Fetches paginated `.gridlove-posts .layout-masonry` cards via `[posts.js:posts]`.
- `getSearchPosts` (`[posts.js:getSearchPosts]`): Searches `/search/${searchQuery}/page/${page}/` via `[posts.js:posts]`.
- `getMeta` (`[meta.js:getMeta]`): Extracts clean title, image, movie/series classification, and formatted download/episode link groups (`[meta.js:formatSeasonLinks]`).
- `getStream` (`[stream.js:getStream]`): Bypasses `thenaukriadda`/`sid=` shortlinks (`[stream.js:bypassThenaukriadda]`) and resolves streams via `[stream.js:hubcloudExtractor]`, `[stream.js:gdflixExtractor]`, `[stream.js:extractStreamsFromDriveseed]`, or direct media URL matching.
- Subdirectories: None.

## Invariants
- `[posts.js:getBaseUrl]` and `[meta.js:getBaseUrl]` resolve the `"UhdMovies"` key from `[posts.js:urlsEndpoint]` with a `36e5` ms (1 hour) cache.
- `[posts.js:getWithWAF]` and `[meta.js:getWithWAF]` fall back to `providerContext.openWebView` (`waitForCookie: "cf_clearance"`) on HTTP 403 and retry using `wafResult.cookie`.
- `[meta.js:getMeta]` parses sections between `.mks_separator` markers (falling back to `<hr>`), drops junk sections/links (`isJunkText`, `isJunkLink`, including `"zip"` links), and formats season headings with `[meta.js:formatSeasonTitle]`.
- `[stream.js:hubcloudExtractor]` orders extracted streams according to `isDownload` and `[kvStore]` server preference (`UHDMovies_preferredDownloadServer` or `preferredDownloadServer`).

## Side Effects
- HTTP requests via `fetch` (`[posts.js:fetchProviderUrls]`, `[meta.js:fetchProviderUrls]`, `[stream.js:hubcloudExtractor]`, `[stream.js:gdflixExtractor]`) and `providerContext.axios` to UHDMovies, `thenaukriadda`, `driveseed`/`driveleech`/`appdrive`, HubCloud, GDFlix, `api.gofile.io`, and `https://gofile.io/js/wt.obf.js`.
- Dynamic evaluation of remote obfuscated JS via `new Function(...)` on `wt.obf.js` (`[stream.js:getOrFetchGenerateWT]`).
- Interactive WAF WebView prompts via `providerContext.openWebView` on HTTP 403 in `[posts.js:getWithWAF]`, `[meta.js:getWithWAF]`, `[stream.js:hubcloudExtractor]`, and `[stream.js:gdflixExtractor]`.
- Reads, writes, and deletes `"gofile_account_token"` and reads `"UHDMovies_preferredDownloadServer"` / `"preferredDownloadServer"` in `providerContext.kvStore`.
- Mutates global cache `providerGlobal.__vegaProviderBaseUrlCache__` / `globalThis.__vegaProviderBaseUrlCache__` and module-level Gofile caches (`[stream.js:cachedAccountToken]`, `[stream.js:cachedGenerateWT]`, `[stream.js:cachedWTTime]`).

## Verification
- Run: `./gradlew testDebugUnitTest`
