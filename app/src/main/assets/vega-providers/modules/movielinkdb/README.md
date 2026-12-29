# movielinkdb

## Overview
Vega provider module (`@vega-provider movielinkdb`, `@vega-version 1.02`) for MovielinkDB/MovielinkBD that scrapes catalog/search pages, XOR-decodes obfuscated episode/download links, and extracts direct streams from FSL, GP, InstantCloud, and HubCloud/Gofile hosts.

## Interface
- `[catalog.js:catalog]`: Exports 5 catalog filters (`Recently Updated`, `Movies`, `Series`, `Indonesian`, `Bangla`).
- `[posts.js:getPosts]` & `[posts.js:getSearchPosts]`: Fetch and parse `.movie-card, .ml-card` elements (`[posts.js:fetchPosts]`).
- `[meta.js:getMeta]`: Scrapes metadata and decodes `data-dl` anchors (`[meta.js:parseDownloadAnchor]`, `[meta.js:decodeDownloadLink]`), grouping `#mlbdEpisodeDownloadGrid .ep-card` entries by quality and prepending `.mlbd-download-button-wrap` bundle links.
- `[episodes.js:getEpisodes]`: Scrapes `#mlbdEpisodeDownloadGrid .ep-card` and `.mlbd-download-button-wrap` links, decodes `data-dl` payloads (`[episodes.js:decodeDownloadLink]`), and sorts by season, episode, and quality.
- `[stream.js:getStream]`: Dispatches candidate links to `[stream.js:extractFsl]`, `[stream.js:extractGp]`, `[stream.js:extractGeneric]`, and `[stream.js:hubcloudExtractor]`, with a `_csrf` form POST unlock fallback when no initial candidates match.

## Invariants
- `[posts.js:fetchPosts]` resolves `"movielinkbd"` then `"movielinkdb"` via `[posts.js:getBaseUrl]`, falling back to `"https://movielinkbd.at"`, and caps results at `20` on page 1 (`100` on later pages).
- `[episodes.js:decodeDownloadLink]` and `[meta.js:decodeDownloadLink]` XOR-decrypt base64 payloads (`[episodes.js:base64ToBinary]`) using a 32-bit LCG (`Math.imul(x, 1103515245) + 12345`) seeded with hex `data-ds` stepped `data-dr` rounds.
- `[stream.js:isMediaTarget]` filters out non-HTTP(S), `t.me`/`telegram.me`, same-origin `/how2download`/`/file`, and `.html`/`.php` URLs.
- `[stream.js:getOrFetchGenerateWT]` executes `https://gofile.io/js/wt.obf.js` via `new Function(...)` with a `108e5` ms cache.

## Side Effects
- Performs outbound HTTP requests (`fetch` and `providerContext.axios`) to `urls.json`, MovielinkDB pages, FSL, GP, InstantCloud, HubCloud, `api.gofile.io`, and `gofile.io/js/wt.obf.js`.
- Mutates `(providerGlobal || globalThis).__vegaProviderBaseUrlCache__` and Gofile module globals (`cachedAccountToken`, `cachedGenerateWT`, `cachedWTTime`).
- Reads/writes/deletes `providerContext.kvStore` entries (`gofile_account_token`, `preferredDownloadServer`).

## Verification
- Run: `./gradlew testDebugUnitTest`
