# katmovies

## Overview
KatMovies provider module (`@vega-provider katmovies`, `@vega-version 1.39`) for scraping SvelteKit-powered KatMovies listings, parsing KMHD/KMPhotos/GDFlix/HubCloud packs and episodes with Cinemeta/TheIntroDB enrichment, and resolving multi-host download streams.

## Interface
- `catalog.js:catalog` - Static array of three categories (`Latest`, `Netflix`, `Amazon Prime`).
- `catalog.js:genres` - Static array of ten genre filters under `/category/*`.
- `posts.js:getPosts` - Fetches paginated home/category pages and parses SvelteKit `resolve(...)` payloads or HTML cards.
- `posts.js:getSearchPosts` - Fetches `/?s={query}&page={page}` search results.
- `meta.js:getMeta` - Parses SvelteKit `post_content` or HTML metadata, collects `/pack/` and direct quality links, formats season titles, and enriches via Cinemeta and TheIntroDB.
- `episodes.js:getEpisodes` - Extracts episode links from GDFlix `/pack`, KMHD/KMPhotos SvelteKit `info` or Chibi API `api/v1/file/{packId}`, or unlocked HTML pages, enriching with Cinemeta and TheIntroDB skip timings.
- `stream.js:getStream` - Resolves KMHD/KMPhotos links (`extractKmhdLink`) and delegates to `gdflixExtractor` or `hubcloudExtractor`.
- `settings.js:getSettingsSchema` - Returns descriptors for `katmovies_quickDownload`, `katmovies_preferredDownloadServer`, and `katmovies_skipTimings`.

## Invariants
- Base URL resolution queries key `"kat"` in `urls.json`; SvelteKit payloads are parsed by evaluating `resolve({ id: ..., data: ..., error: ...})` expressions in `parseSvelteData`.
- `getWithWAF` intercepts HTTP 403 responses and retries after solving Cloudflare via `providerContext.openWebView` (`waitForCookie: "cf_clearance"`).
- `meta.js:getMeta` embeds `cinemetaMeta` context on `/pack/` `episodesLink` URLs and directly enriches inline `directLinks` when no pack link is used.

## Side Effects
- Network calls: Fetches `urls.json` (`fetch`), KatMovies pages, GDFlix, KMHD/KMPhotos, `api.dandndn.one` (or derived `PUBLIC_CHIBI_PATH` host), HubCloud, Gofile (`api.gofile.io`, `wt.obf.js`), Cinemeta, TMDB external IDs, and TheIntroDB.
- Interactive verification: Invokes `providerContext.openWebView` on HTTP 403 WAF responses in `getWithWAF` and `hubcloudExtractor`/`gdflixExtractor`.
- State/Storage mutations: Reads/writes/deletes `providerContext.kvStore` (`katmovies_quickDownload`, `katmovies_preferredDownloadServer`, `preferredDownloadServer`, `katmovies_skipTimings`, `gofile_account_token`), updates module variables (`cachedAccountToken`, `cachedGenerateWT`, `cachedWTTime`), and caches `urls.json`, Cinemeta, and TheIntroDB responses on `providerGlobal || globalThis`.

## Verification
- Run: `./gradlew testDebugUnitTest`
