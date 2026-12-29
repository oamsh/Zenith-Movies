# vega

## Overview
Primary VegaMovies provider module (`@vega-version 2.52`) supporting catalog/genre scraping, JSON search (`/search.php`), metadata and multi-season/episode extraction with Cinemeta and TheIntroDB enrichment, and multi-host stream resolution (VegaDrive, Buzzheavier, Transfer.it/Mega, Gofile, Pixeldrain, FastDL, Filepress, and HubCloud).

## Interface
- `catalog` (`[catalog.js:catalog]`): Catalog tabs (`New`, `Netflix`, `Amazon Prime`, `Apple TV+`).
- `genres` (`[catalog.js:genres]`): Genre filters (`Action` through `Western`).
- `getPosts` (`[posts.js:getPosts]`): Fetches paginated listing pages using `fetch` inside `[posts.js:posts]`.
- `getSearchPosts` (`[posts.js:getSearchPosts]`): Queries `${baseUrl}/search.php?q=...&page=...` via `providerContext.axios`.
- `getMeta` (`[meta.js:getMeta]`): Scrapes post details, quality/season links (`[meta.js:formatSeasonLinks]`), embeds `#cinemetaMeta=` context (`[meta.js:addCinemetaContext]`), and applies Cinemeta metadata (`[meta.js:applyCinemeta]`).
- `getEpisodes` (`[episodes.js:getEpisodes]`): Extracts episode links (encoding `{ hubcloud, vegadrive }` JSON when both exist), enriches via Cinemeta (`[episodes.js:enrichCinemetaEpisodes]`), and attaches TheIntroDB skip intervals (`[episodes.js:enrichEpisodesWithSkipTimings]`).
- `getStream` (`[stream.js:getStream]`): Resolves streams from VegaDrive (`[stream.js:vegadriveExtractor]`), HubCloud (`[stream.js:hubcloudExtractor]`), FastDL, Filepress, or dotlink intermediate pages.
- `getSettingsSchema` (`[settings.js:getSettingsSchema]`): Exposes `vega_quickDownload`, `vega_preferredDownloadServer`, and `vega_skipTimings`.
- Subdirectories: None.

## Invariants
- `[posts.js:getBaseUrl]` and `[meta.js:getBaseUrl]` resolve the `"Vega"` key from `[posts.js:urlsEndpoint]` with a `36e5` ms (1 hour) cache.
- `[meta.js:getMeta]` and `[episodes.js:getEpisodes]` default `quickDownload` to `true` when `vega_quickDownload` is unset (`null == quickDownload || quickDownload`), and `[episodes.js:getEpisodes]` queries TheIntroDB unless `vega_skipTimings` is explicitly falsy.
- `[episodes.js:getEpisodes]` strips `.unili-content,.code-block-1` before scanning episode headings and encodes `{ hubcloud, vegadrive }` JSON strings when a single episode offers both hosts.
- `[stream.js:vegadriveExtractor]` follows at most 8 mirror redirects (`redirects >= 8` throws) and fans out across `["buzzheavier", "gofile", "pixeldrain", "transferit"]`.
- `[stream.js:hubcloudExtractor]` sorts streams according to `isDownload` and `[kvStore]` server preference (`vega_preferredDownloadServer` or `preferredDownloadServer`).

## Side Effects
- HTTP requests via `fetch` (`[posts.js:fetchProviderUrls]`, `[posts.js:posts]`, `[meta.js:fetchProviderUrls]`, `[stream.js:hubcloudExtractor]`) and `providerContext.axios` to Vega, `v3-cinemeta.strem.io`, `api.themoviedb.org`, `api.theintrodb.org`, VegaDrive, Buzzheavier, `g.api.mega.co.nz`, FastDL, Filepress (`/api/file/downlaod/`, `/api/file/downlaod2/`), HubCloud, Pixeldrain, `api.gofile.io`, and `https://gofile.io/js/wt.obf.js`.
- Dynamic evaluation of remote obfuscated JS via `new Function(...)` on `wt.obf.js` (`[stream.js:getOrFetchGenerateWT]`).
- Interactive WAF WebView prompt via `providerContext.openWebView` on HTTP 403 in `[stream.js:hubcloudExtractor]`.
- Reads, writes, and deletes `"gofile_account_token"` and reads `"vega_quickDownload"`, `"vega_skipTimings"`, `"vega_preferredDownloadServer"`, and `"preferredDownloadServer"` in `providerContext.kvStore`.
- Mutates global caches on `providerGlobal` / `globalThis` (`__vegaProviderBaseUrlCache__`, `__vegaCinemetaCache__`, `__vegaTheIntroDbCache__`) and module-level Gofile caches (`[stream.js:cachedAccountToken]`, `[stream.js:cachedGenerateWT]`, `[stream.js:cachedWTTime]`).

## Verification
- Run: `./gradlew testDebugUnitTest`
