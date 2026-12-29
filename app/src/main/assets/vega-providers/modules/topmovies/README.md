# topmovies

## Overview
TopMovies provider module (`@vega-version 1.18`) for browsing OTT/genre catalogs, scraping movie and multi-season series metadata with Cinemeta/TheIntroDB enrichment, and resolving streams through multi-stage shortlink bypasses (`thenaukriadda`, legacy `_wp_http`, `unblockedgames`/`leechpro`) and DriveSeed/HubCloud/GDFlix extractors.

## Interface
- `catalog` (`[catalog.js:catalog]`): Catalog tabs (`Latest`, `Netflix`, `Hotstar`, `Amazon Prime`).
- `genres` (`[catalog.js:genres]`): OTT and genre filters (`Apple TV+`, `Disney+`, `Hulu`, `Crunchyroll`, `Action` through `Sci-Fi`).
- `getPosts` (`[posts.js:getPosts]`): Fetches paginated catalog cards via `[posts.js:posts]` and `[posts.js:fetchWithRetry]`.
- `getSearchPosts` (`[posts.js:getSearchPosts]`): Fetches paginated search results from `/search/${searchQuery}/page/${page}/` via `[posts.js:posts]`.
- `getMeta` (`[meta.js:getMeta]`): Scrapes IMDb/title metadata, formats season links (`[meta.js:formatSeasonLinks]`), embeds `#cinemetaMeta=` context (`[meta.js:addCinemetaContext]`), and applies Cinemeta metadata (`[meta.js:applyCinemetaMeta]`).
- `getEpisodes` (`[episodes.js:getEpisodes]`): Resolves episode link pages, enriches episode metadata via Cinemeta (`[episodes.js:enrichCinemetaEpisodes]`), and attaches TheIntroDB skip intervals (`[episodes.js:enrichEpisodesWithSkipTimings]`).
- `getStream` (`[stream.js:getStream]`): Unwraps movie link pages (`[stream.js:modGetEpisodeLinks]`), bypasses shortlinks (`[stream.js:bypassThenaukriadda]`, `[stream.js:bypassLegacyWpHttp]`), and extracts streams via `[stream.js:hubcloudExtractor]`, `[stream.js:gdflixExtractor]`, `[stream.js:extractStreamsFromDriveseed]`, or direct media URL matching.
- `getSettingsSchema` (`[settings.js:getSettingsSchema]`): Exposes the `topmovies_skipTimings` toggle (default `true`).
- Subdirectories: None.

## Invariants
- `[posts.js:getBaseUrl]` and `[meta.js:getBaseUrl]` resolve the `"Topmovies"` key from `[posts.js:urlsEndpoint]` with a `36e5` ms (1 hour) cache; `[posts.js:fetchWithRetry]` and `[meta.js:getMeta]` retry up to 2 times on `ECONNRESET` with a `400` ms delay.
- `[episodes.js:getEpisodes]` strips `#cinemetaMeta=...` before fetching (`[episodes.js:readCinemetaContext]`), decodes base64 `url=` parameters when present, and only fetches TheIntroDB timings if `topmovies_skipTimings` is unset or truthy (`null == skipTimings || skipTimings`) and `imdbId` matches `/^tt\d+$/`.
- `[stream.js:getStream]` resolves movie pages through `[stream.js:modGetEpisodeLinks]` before shortlink/host dispatch unless the URL already targets a known bypass or host domain.
- `[stream.js:hubcloudExtractor]` sorts streams according to `isDownload` and `[kvStore]` server preference (`TopMovies_preferredDownloadServer` or `preferredDownloadServer`).

## Side Effects
- HTTP requests via `fetch` (`[posts.js:fetchProviderUrls]`, `[meta.js:fetchProviderUrls]`, `[stream.js:hubcloudExtractor]`, `[stream.js:gdflixExtractor]`) and `providerContext.axios` to TopMovies, `v3-cinemeta.strem.io`, `api.themoviedb.org`, `api.theintrodb.org`, `thenaukriadda`, `moviesleech.club`, `unblockedgames`/`leechpro`, `driveseed`/`driveleech`/`appdrive`, HubCloud, GDFlix, `api.gofile.io`, and `https://gofile.io/js/wt.obf.js`.
- Dynamic evaluation of remote obfuscated JS via `new Function(...)` on `wt.obf.js` (`[stream.js:getOrFetchGenerateWT]`).
- Interactive WAF WebView prompts via `providerContext.openWebView` on HTTP 403 in `[stream.js:hubcloudExtractor]` and `[stream.js:gdflixExtractor]`.
- Reads, writes, and deletes `"gofile_account_token"` and reads `"topmovies_skipTimings"`, `"TopMovies_preferredDownloadServer"`, and `"preferredDownloadServer"` in `providerContext.kvStore`.
- Mutates global caches on `providerGlobal` / `globalThis` (`__vegaProviderBaseUrlCache__`, `__vegaCinemetaCache__`, `__vegaTheIntroDbCache__`) and module-level Gofile caches (`[stream.js:cachedAccountToken]`, `[stream.js:cachedGenerateWT]`, `[stream.js:cachedWTTime]`).

## Verification
- Run: `./gradlew testDebugUnitTest`
