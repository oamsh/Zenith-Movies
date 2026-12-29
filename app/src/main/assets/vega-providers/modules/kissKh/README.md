# kissKh

## Overview
Vega provider module (`@vega-provider kissKh`, `@vega-version 1.5`) for browsing, searching, inspecting, and streaming dramas/movies from KissKH using dynamically resolved base URLs and AES-CBC-signed API requests.

## Interface
- `[catalog.js:catalog]`: Exports 4 catalog filters (`Latest`, `Hollywood`, `Anime`, `K Drama`) targeting `/api/DramaList/List`.
- `[catalog.js:genres]`: Exports an empty genre list (`[]`).
- `[posts.js:getPosts]`: Fetches drama listings (`&type=0`) using `[posts.js:getBaseUrl]` (`"kissKh"`).
- `[posts.js:getSearchPosts]`: Searches `/api/DramaList/Search?q=...&type=0` using `[posts.js:getBaseUrl]`.
- `[meta.js:getMeta]`: Fetches drama JSON from `link`, classifies `movie` vs `series` by `episodesCount`, and reverses `data.episodes` into `linkList`.
- `[stream.js:getStream]`: Scrapes runtime config (`[stream.js:getKisskhConfig]`), generates encrypted `kkey` tokens (`[stream.js:generateKisskhKey]`), fetches subtitles (`/api/Sub/${episodeId}`) and episode stream JSON (`/api/DramaList/Episode/${episodeId}.png`), expands `.m3u8` master playlists, and prioritizes MP4 streams when `isDownload` is true.

## Invariants
- `[posts.js:fetchProviderUrls]` and `[stream.js:fetchProviderUrls]` cache `urls.json` on `(providerGlobal || globalThis).__vegaProviderBaseUrlCache__` for `36e5` ms (1 hour) and coalesce concurrent `request` promises.
- `[stream.js:getKisskhConfig]` caches `viGuid`, `subGuid`, `appVer`, and `platformVer` in module-level `cachedConfig`/`configFetchedAt` for `36e5` ms, falling back to `DEFAULT_CONFIG` (`https://kisskh.is`).
- `[stream.js:generateKisskhKey]` depends on AES lookup tables initialized at load time (`initTables`) and PKCS#7 padding (`[stream.js:pkcs7Pad]`) using `[stream.js:encryptBlock]` and `[stream.js:stringHash]`.

## Side Effects
- `[posts.js:fetchProviderUrls]` and `[stream.js:fetchProviderUrls]` call `fetch` on `https://raw.githubusercontent.com/Zenda-Cross/vega-providers/refs/heads/main/urls.json` and mutate `__vegaProviderBaseUrlCache__`.
- `[posts.js:getPosts]`, `[posts.js:getSearchPosts]`, `[meta.js:getMeta]`, and `[stream.js:getStream]` issue outbound HTTP GET requests via `providerContext.axios` and log diagnostics via `console.log`/`console.warn`/`console.error`.
- `[stream.js:getKisskhConfig]` mutates module-level `cachedConfig` and `configFetchedAt`.

## Verification
- Run: `./gradlew testDebugUnitTest`
