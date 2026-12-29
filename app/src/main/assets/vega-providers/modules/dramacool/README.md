# dramacool

## Overview
DramaCool scraper provider module (`@vega-provider dramacool`, `@vega-version 1.4`) for browsing Asian dramas and movies, scraping episode lists, and decrypting VidBasic player streams.

## Interface
- `catalog.js:catalog` - Static array of two listing filters (`Recently Added` -> `/recently-added`, `Most Popular` -> `/most-popular-drama`).
- `posts.js:getPosts` - Scrapes paginated drama/episode cards (`ul.list-episode-item li, ul.list-movie li, ul.list-star li`) from the resolved base URL.
- `posts.js:getSearchPosts` - Scrapes paginated search results from `/search?type=drama&keyword=...`.
- `meta.js:getMeta` - Resolves episode links to `/drama-detail/` pages when needed, scrapes title, poster, synopsis, tags, and reversed chronological `ul.all-episode li` entries.
- `stream.js:getStream` - Resolves episode iframe embeds, decrypts VidBasic `script[data-name='crypto']` `data-value` and `sub` URL parameters via pure-JS AES-256-CBC, and collects direct `.m3u8`/`.mp4` `data-video` links.

## Invariants
- Base URL resolution checks `providerContext.getBaseUrl("dramacool")` / `providerContext.getBaseUrl("asianc")`, falls back to `urls.json` (`dramacool` / `asianc`), and defaults to `https://asianc.id`.
- `decryptVidbasicAes` requires a 32-byte key (`DEFAULT_KEY`), 16-byte IV (`DEFAULT_IV`), valid PKCS#7 padding (`1..16`), and accepts only `http`-prefixed decrypted URLs.
- Episode links extracted in `meta.js:getMeta` are reversed (`episodeElements.reverse()`) so `directLinks` appear in ascending episode order.

## Side Effects
- Network calls: Fetches `https://raw.githubusercontent.com/Zenda-Cross/vega-providers/refs/heads/main/urls.json` via `fetch`, and requests DramaCool, VidBasic embed, and `3rdplayer` pages via `providerContext.axios.get`.
- State mutations: Caches fetched `urls.json` configuration for 1 hour (`36e5` ms) on `(providerGlobal || globalThis).__vegaProviderBaseUrlCache__`.

## Verification
- Run: `./gradlew testDebugUnitTest`
