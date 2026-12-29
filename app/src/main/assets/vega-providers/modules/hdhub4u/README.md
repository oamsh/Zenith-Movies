# hdhub4u

## Overview
HDHub4u provider module (`@vega-provider hdhub4u`, `@vega-version 2.30`) for browsing `.recent-movies` catalogs, Pingora search, Cinemeta/TheIntroDB-enriched series and movie metadata, and multi-quality HubDrive/HubCloud/R2 stream extraction.

## Interface
- `catalog.js:catalog` - Static array of four categories (`Latest`, `Web Series`, `Hollywood `, `South Movies`).
- `catalog.js:genres` - Static array of ten genre filters under `/category/*`.
- `posts.js:getPosts` - Fetches listing pages and parses `.recent-movies` children.
- `posts.js:getSearchPosts` - Queries `https://search.pingora.fyi/collections/post/documents/search` JSON `hits`.
- `meta.js:getMeta` - Scrapes `.page-body`/`.entry-content` metadata, groups series episode links by quality, enriches series `directLinks` via Cinemeta and TheIntroDB, and formats season titles.
- `stream.js:decodeString` - Decodes Base64 -> Base64 -> ROT13 -> Base64 -> JSON obfuscated redirect payloads.
- `stream.js:getStream` - Resolves `reurl` / `s('o',...)` obfuscated links, `r2.dev` HubCDN links, preferred-resolution multi-quality pages, HubDrive, and HubCloud mirrors.
- `settings.js:getSettingsSchema` - Returns descriptors for `hdhub4u_preferredQualities`, `hdhub4u_quickDownload`, `hdhub4u_preferredDownloadServer`, and `hdhub4u_skipTimings`.

## Invariants
- Base URL resolution queries key `"hdhub"` in `urls.json`, and HDHub4u requests send `hdbHeaders` (`Cookie: "xla=s4t"`, `Referer: "https://google.com"`).
- `stream.js:getStream` selects episode/multi-quality links matching `hdhub4u_preferredQualities` (default `["1080"]`) or the nearest available resolution, ordered highest quality first.
- Series episode metadata and skip timings are enriched directly inside `meta.js:getMeta` (no `episodes.js` module is present).

## Side Effects
- Network calls: Fetches `urls.json` (`fetch`), HDHub4u HTML (`fetch` in `posts.js`, `axios` in `meta.js`/`stream.js`), `search.pingora.fyi`, Cinemeta, TMDB external IDs, TheIntroDB, HubDrive, HubCloud, and Gofile (`api.gofile.io`, `wt.obf.js`).
- Interactive verification: Invokes `providerContext.openWebView` on HubCloud HTTP 403 WAF responses.
- State/Storage mutations: Reads/writes/deletes `providerContext.kvStore` (`hdhub4u_preferredQualities`, `hdhub4u_quickDownload`, `hdhub4u_preferredDownloadServer`, `preferredDownloadServer`, `hdhub4u_skipTimings`, `gofile_account_token`), updates module variables (`cachedAccountToken`, `cachedGenerateWT`, `cachedWTTime`), and caches `urls.json`, Cinemeta, and TheIntroDB responses on `providerGlobal || globalThis`.

## Verification
- Run: `./gradlew testDebugUnitTest`
