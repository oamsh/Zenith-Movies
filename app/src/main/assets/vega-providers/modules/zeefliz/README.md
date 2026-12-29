# zeefliz

## Overview
ZeeFliz provider module (`@vega-version 1.41`) providing Cloudflare-aware catalog scraping, search, Cinemeta/TheIntroDB-enriched series and movie metadata, and multi-host stream extraction across ZCloud, HubCloud, GDFlix, and Filepress.

## Interface
- `catalog` (`[catalog.js:catalog]`): Catalog tabs (`Trending`, `Shows`).
- `getPosts` (`[posts.js:getPosts]`): Fetches paginated `section.site-main article.post` cards via `[posts.js:fetchPosts]` and `[posts.js:getPage]`.
- `getSearchPosts` (`[posts.js:getSearchPosts]`): Queries `/?s=...&paged=...` via `[posts.js:fetchPosts]` and `[posts.js:getPage]`.
- `getMeta` (`[meta.js:getMeta]`): Scrapes title, IMDb ID, series/movie download links, appends `#cinemetaMeta=` context (`[meta.js:addCinemetaContext]`), and applies Cinemeta metadata (`[meta.js:applyCinemetaMeta]`).
- `getEpisodes` (`[episodes.js:getEpisodes]`): Extracts episode links from `.entry-content,.entry-inner`, enriches via Cinemeta (`[episodes.js:enrichCinemetaEpisodes]`), and attaches TheIntroDB skip intervals (`[episodes.js:enrichEpisodesWithSkipTimings]`).
- `getStream` (`[stream.js:getStream]`): Unwraps movie/nexdrive/dotlink/multicloud pages and Filepress links, then dispatches to `[stream.js:gdflixExtractor]`, `[stream.js:zcloudExtractor]`, or `[stream.js:hubcloudExtractor]`.
- `getSettingsSchema` (`[settings.js:getSettingsSchema]`): Exposes `zeefliz_quickDownload`, `zeefliz_preferredDownloadServer`, and `zeefliz_skipTimings`.
- Subdirectories: None.

## Invariants
- `[posts.js:getBaseUrl]` and `[meta.js:getBaseUrl]` resolve the `"zeefliz"` key from `[posts.js:urlsEndpoint]` with a `36e5` ms (1 hour) cache.
- `[posts.js:getPage]`, `[meta.js:getPage]`, `[episodes.js:getPage]`, and `[stream.js:getPage]` detect Cloudflare challenges (`challenged`), require `providerContext.openWebView` when challenged, reject cross-origin verification redirects (`new URL(result.url || url).origin !== origin`), and persist verified sessions under `"cloudflare:<origin>"`.
- `[posts.js:fetchPosts]` caps catalog output at 100 items (`catalog.slice(0, 100)`).
- `[meta.js:getMeta]` excludes `playdrive.` links on movies, sets `quickDownload: Boolean(kvStore.get("zeefliz_quickDownload"))`, whereas `[episodes.js:getEpisodes]` defaults `quickDownload` to `true` when unset (`null == quickDownload || quickDownload`) and queries TheIntroDB unless `zeefliz_skipTimings` is false.
- `[stream.js:hubcloudExtractor]` sorts extracted streams according to `isDownload` and `[kvStore]` server preference (`zeefliz_preferredDownloadServer` or `preferredDownloadServer`).

## Side Effects
- HTTP requests via `fetch` (`[posts.js:fetchProviderUrls]`, `[meta.js:fetchProviderUrls]`, `[stream.js:hubcloudExtractor]`, `[stream.js:zcloudExtractor]`, `[stream.js:gdflixExtractor]`) and `providerContext.axios` to ZeeFliz, `v3-cinemeta.strem.io`, `api.themoviedb.org`, `api.theintrodb.org`, ZCloud, HubCloud, GDFlix, Filepress (`/api/file/downlaod/`, `/api/file/downlaod2/`), Pixeldrain, `api.gofile.io`, and `https://gofile.io/js/wt.obf.js`.
- Dynamic evaluation of remote obfuscated JS via `new Function(...)` on `wt.obf.js` (`[stream.js:getOrFetchGenerateWT]`).
- Interactive WebView prompts via `providerContext.openWebView` for Cloudflare/WAF checks in `getPage`, `[stream.js:hubcloudExtractor]`, `[stream.js:zcloudExtractor]`, and `[stream.js:gdflixExtractor]`.
- Reads, writes, and deletes `"cloudflare:<origin>"`, `"zcloud-session:<origin>"`, and `"gofile_account_token"`, and reads `"zeefliz_quickDownload"`, `"zeefliz_skipTimings"`, `"zeefliz_preferredDownloadServer"`, and `"preferredDownloadServer"` in `providerContext.kvStore`.
- Mutates global caches on `providerGlobal` / `globalThis` (`__vegaProviderBaseUrlCache__`, `__vegaCinemetaCache__`, `__vegaTheIntroDbCache__`) and module-level Gofile caches (`[stream.js:cachedAccountToken]`, `[stream.js:cachedGenerateWT]`, `[stream.js:cachedWTTime]`).

## Verification
- Run: `./gradlew testDebugUnitTest`
