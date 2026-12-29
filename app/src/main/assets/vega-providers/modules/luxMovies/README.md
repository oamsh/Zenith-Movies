# luxMovies

## Overview
Vega provider module (`@vega-provider luxMovies`, `@vega-version 2.37`) that scrapes LuxMovies catalogs, search results, metadata, and episode links, enriches series data with Cinemeta/TMDB and TheIntroDB skip timings, and resolves HubCloud/Gofile/Filepress streams.

## Interface
- `[catalog.js:catalog]`: Exports 4 catalog filters (`New`, `Netflix`, `Amazon Prime`, `4K Movies`).
- `[catalog.js:genres]`: Exports 20 genre filters (`Action` through `Western`).
- `[posts.js:getPosts]`: Fetches HTML listing pages via `fetch` (`[posts.js:posts]`) using `[posts.js:getBaseUrl]` (`"lux"`).
- `[posts.js:getSearchPosts]`: Queries `${baseUrl}/search.php` via `providerContext.axios` and maps `hits` documents.
- `[meta.js:getMeta]`: Scrapes title pages, formats season titles (`[meta.js:formatSeasonLinks]`), enriches metadata via `[meta.js:getCinemetaMeta]`/`[meta.js:applyCinemetaMeta]`, and appends `cinemetaMeta` hash context (`[meta.js:addCinemetaContext]`) to `episodesLink`.
- `[episodes.js:getEpisodes]`: Reads `cinemetaMeta` hash context (`[episodes.js:readCinemetaContext]`), scrapes episode links, and enriches with Cinemeta (`[episodes.js:enrichCinemetaEpisodes]`) and TheIntroDB skip intervals (`[episodes.js:enrichEpisodesWithSkipTimings]`).
- `[settings.js:getSettingsSchema]`: Exports user settings schema (`luxMovies_quickDownload`, `luxMovies_preferredDownloadServer`, `luxMovies_skipTimings`).
- `[stream.js:getStream]`: Resolves Filepress movie links and delegates extraction to `[stream.js:hubcloudExtractor]` and `[stream.js:gofileExtractor]`.

## Invariants
- `[meta.js:fetchProviderUrls]` and `[posts.js:fetchProviderUrls]` share `(providerGlobal || globalThis).__vegaProviderBaseUrlCache__` (1-hour TTL); Cinemeta and TheIntroDB helpers share `__vegaCinemetaCache__` (`[episodes.js:getCache]`, `[meta.js:getCache2]`) and `__vegaTheIntroDbCache__` (`[episodes.js:getIntroDbCache]`).
- `[stream.js:getOrFetchGenerateWT]` executes `https://gofile.io/js/wt.obf.js` via `new Function(...)` and caches `cachedGenerateWT` for `108e5` ms (3 hours).
- `[stream.js:hubcloudExtractor]` honors `luxMovies_preferredDownloadServer` (falling back to `preferredDownloadServer`) in `providerContext.kvStore` and invokes `providerContext.openWebView` on HTTP 403 responses to obtain `cf_clearance`.
- `[meta.js:getMeta]` and `[episodes.js:getEpisodes]` respect `luxMovies_quickDownload` and `luxMovies_skipTimings` (defaulting to `true` when unset).

## Side Effects
- Makes outbound HTTP requests (`fetch` and `providerContext.axios`) to `raw.githubusercontent.com` (`urls.json`), LuxMovies domain, `api.themoviedb.org`, `v3-cinemeta.strem.io`, `api.theintrodb.org`, `api.gofile.io`, `gofile.io/js/wt.obf.js`, Filepress, HubCloud, and Pixeldrain.
- Mutates `providerGlobal`/`globalThis` caches (`__vegaProviderBaseUrlCache__`, `__vegaCinemetaCache__`, `__vegaTheIntroDbCache__`) and Gofile globals (`cachedAccountToken`, `cachedGenerateWT`, `cachedWTTime`).
- Reads/writes/deletes `providerContext.kvStore` keys (`gofile_account_token`, `luxMovies_quickDownload`, `luxMovies_preferredDownloadServer`, `luxMovies_skipTimings`, `preferredDownloadServer`) and may open `providerContext.openWebView`.

## Verification
- Run: `./gradlew testDebugUnitTest`
