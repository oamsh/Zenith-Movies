# movies4u

## Overview
Vega provider module (`@vega-provider movies4u`, `@vega-version 1.32`) that scrapes Movies4u listings, solves `slowAES` anti-DDoS cookie challenges, enriches metadata/episodes with Cinemeta/TMDB and TheIntroDB skip intervals, and resolves streams via FastDL, Filepress, HubCloud, and Gofile.

## Interface
- `[catalog.js:catalog]`: Exports 2 catalog filters (`Latest`, `Web Series`).
- `[posts.js:getPosts]` & `[posts.js:getSearchPosts]`: Fetch and scrape movie/series cards via `[posts.js:fetchPosts]`.
- `[meta.js:getMeta]`: Scrapes metadata and quality-grouped links (excluding `batch`/`zip`/`pack` and `.apk`/`.zip`), formats season titles (`[meta.js:formatSeasonLinks]`), and enriches with `[meta.js:getCinemetaMeta]` and `cinemetaMeta` hash context (`[meta.js:addCinemetaContext]`).
- `[episodes.js:getEpisodes]`: Reads `cinemetaMeta` hash context (`[episodes.js:readCinemetaContext]`), scrapes episode links matching `hubcloud|hubdrive|mdrive|fastdl|filebee|gdflix|vcloud`, and enriches with Cinemeta (`[episodes.js:enrichCinemetaEpisodes]`) and TheIntroDB skip timings (`[episodes.js:enrichEpisodesWithSkipTimings]`).
- `[settings.js:getSettingsSchema]`: Exports user settings schema (`movies4u_quickDownload`, `movies4u_preferredDownloadServer`, `movies4u_skipTimings`).
- `[stream.js:getStream]`: Bypasses HTTP 403 WAF via `providerContext.openWebView`, resolves `fastdl.zip` (`reurl`) and Filepress APIs, and delegates to `[stream.js:hubcloudExtractor]`.

## Invariants
- `[posts.js:fetchPosts]`, `[meta.js:getMeta]`, and `[episodes.js:getEpisodes]` solve `"Please turn JavaScript on and reload the page."` challenges by fetching `${baseUrl}/min.js` and evaluating `slowAES.decrypt` via `new Function(...)` to set the `Antiddos-systems-DH` cookie.
- `[meta.js:fetchProviderUrls]` and `[posts.js:fetchProviderUrls]` share `__vegaProviderBaseUrlCache__` (1-hour TTL); Cinemeta and TheIntroDB helpers share `__vegaCinemetaCache__` and `__vegaTheIntroDbCache__`.
- `[episodes.js:getEpisodes]` and `[meta.js:getMeta]` honor `movies4u_quickDownload` and `movies4u_skipTimings` (default `true`); `[stream.js:hubcloudExtractor]` honors `movies4u_preferredDownloadServer` (or `preferredDownloadServer`).

## Side Effects
- Executes outbound HTTP GET/POST requests to `urls.json`, `movies4u` (`min.js` and HTML pages), `api.themoviedb.org`, `v3-cinemeta.strem.io`, `api.theintrodb.org`, `fastdl.zip`, Filepress, HubCloud, `api.gofile.io`, and `gofile.io/js/wt.obf.js`.
- Mutates `providerGlobal`/`globalThis` caches (`__vegaProviderBaseUrlCache__`, `__vegaCinemetaCache__`, `__vegaTheIntroDbCache__`) and Gofile module caches.
- Reads/writes/deletes `providerContext.kvStore` keys (`gofile_account_token`, `movies4u_quickDownload`, `movies4u_preferredDownloadServer`, `movies4u_skipTimings`, `preferredDownloadServer`) and may invoke `providerContext.openWebView`.

## Verification
- Run: `./gradlew testDebugUnitTest`
