# drive

## Overview
MoviesDrive provider module (`@vega-provider drive`, `@vega-version 2.30`) for catalog browsing, search, Cinemeta- and TheIntroDB-enriched metadata and episode extraction, and multi-host stream resolution (HubCloud, GDFlix, Gofile).

## Interface
- `catalog.js:catalog` - Static array of four catalog categories (`Latest`, `Anime`, `Netflix`, `4K`).
- `catalog.js:genres` - Static array of ten genre filters under `/category/*`.
- `posts.js:getPosts` - Fetches listing pages and parses `.poster-card` items.
- `posts.js:getSearchPosts` - Queries `/search.php?q=...&page=...` JSON `hits`.
- `meta.js:getMeta` - Scrapes post metadata and download/season links, formats season titles, enriches via Cinemeta/TMDB when `imdbId` is present, and embeds `cinemetaMeta` hash context on series season `episodesLink` URLs.
- `episodes.js:getEpisodes` - Parses HubCloud/GDFlix/Pixeldrain/FastDL episode links, enriches episode metadata via Cinemeta, and attaches skip intervals from TheIntroDB.
- `stream.js:getStream` - Resolves HubCloud, GDFlix, and Gofile mirrors into playable/downloadable stream entries sorted by preference.
- `settings.js:getSettingsSchema` - Returns descriptors for `drive_quickDownload`, `drive_preferredDownloadServer`, and `drive_skipTimings`.

## Invariants
- Base URL resolution reads key `"drive"` from `urls.json` (`cacheTtl = 36e5` ms).
- `meta.js:getMeta` attaches `#cinemetaMeta=...` context only for series items with an IMDb ID (`tt...`) and an unambiguously resolved single season; `episodes.js:getEpisodes` extracts and strips that hash before fetching `requestUrl`.
- `episodes.js:getEpisodes` deduplicates per episode title in favor of `HubCloud` over alternate hosts, falling back to `[{title: "Play", link: context.requestUrl}]` when no links match.
- `stream.js:hubcloudExtractor` sorts extracted streams using `drive_preferredDownloadServer` (falling back to `preferredDownloadServer` or `"auto"`) when `isDownload` is true.
- Operations wrap and rethrow errors via `throwProviderError("Drive", ...)`.

## Side Effects
- Network calls: Requests `urls.json` and Drive listing/search pages via `fetch`; requests Drive meta/episode pages, TMDB external IDs, Cinemeta (`v3-cinemeta.strem.io`), TheIntroDB (`api.theintrodb.org`), HubCloud, GDFlix, and Gofile (`api.gofile.io`, `https://gofile.io/js/wt.obf.js` evaluated via `new Function`) via `providerContext.axios` and `fetch`.
- Interactive verification: Invokes `providerContext.openWebView` on HTTP 403 WAF responses in `hubcloudExtractor` and `gdflixExtractor`.
- State/Storage mutations: Reads/writes/deletes `providerContext.kvStore` (`drive_quickDownload`, `drive_preferredDownloadServer`, `preferredDownloadServer`, `drive_skipTimings`, `gofile_account_token`); updates module caches (`cachedAccountToken`, `cachedGenerateWT`, `cachedWTTime`) and global caches (`__vegaProviderBaseUrlCache__`, `__vegaCinemetaCache__`, `__vegaTheIntroDbCache__`).

## Verification
- Run: `./gradlew testDebugUnitTest`
