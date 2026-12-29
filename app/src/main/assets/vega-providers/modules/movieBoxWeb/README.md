# movieBoxWeb

## Overview
Vega provider module (`@vega-provider movieBoxWeb`, `@vega-version 2.17`) targeting `https://officialmoviebox.com`. It parses Nuxt SSR payloads (`#__NUXT_DATA__`), queries trending/BFF endpoints, enumerates episode metadata, and negotiates ECDH P-256 + AES-256-GCM / HMAC-SHA256 Play V2 sessions for stream and caption retrieval.

## Interface
- `[catalog.js:catalog]`: Exports 3 catalog entries (`Trending`, `Movies`, `TV Series`).
- `[catalog.js:genres]`: Exports an empty genre list (`[]`).
- `[posts.js:getPosts]`: Fetches `/wefeed-h5api-bff/subject/trending` for core catalog paths (`[posts.js:fetchCatalogPage]`) or parses HTML/`#__NUXT_DATA__` (`[posts.js:fetchPosts]`).
- `[posts.js:getSearchPosts]`: Fetches `/web/searchResult?keyword=...` on page 1 via `[posts.js:fetchPosts]`.
- `[meta.js:getMeta]`: Loads `/moviesDetail/<slug>`, hydrates `#__NUXT_DATA__` (`[meta.js:parseNuxtDetail]`, `[meta.js:decodeNuxtData]`), and builds JSON-encoded playback payloads per dub (`[meta.js:buildPlaybackLink]`).
- `[episodes.js:getEpisodes]`: Decodes the JSON playback payload (`[episodes.js:decodeLink]`) and generates episode entries with `seasonNumber`, `episodeNumber`, and `resolution` without network calls.
- `[settings.js:getSettingsSchema]`: Exports user settings schema (`quickDownload`, `downloadSubtitle`, `downloadQuality`).
- `[stream.js:getStream]`: Negotiates Play V2 crypto sessions (`[stream.js:negotiateSession]`, `[stream.js:getSession]`), fetches and decrypts `/wefeed-h5api-bff/subject/play/v2` (`[stream.js:fetchPlayV2]`), loads captions (`[stream.js:getCaptions]`), and applies download preferences when `isDownload` is true.

## Invariants
- `defaultBaseUrl` is hardcoded to `"https://officialmoviebox.com"` across `[meta.js:getProviderBaseUrl]`, `[posts.js:getProviderBaseUrl]`, and `[stream.js:getProviderBaseUrl]`.
- `[meta.js:decodeNuxtData]`, `[posts.js:decodeNuxtData]`, and `[stream.js:decodeNuxtData]` reject `__proto__` keys and unsupported Nuxt tags while hydrating `Reactive`, `ShallowReactive`, `Ref`, `ShallowRef`, and `Set`.
- `[stream.js:getSession]` caches crypto sessions per `baseUrl` in `sessionCache` and coalesces in-flight handshakes in `pendingNegotiations`; `[stream.js:fetchPlayV2]` retries once on `KEY_MISSING`, `KEY_EXPIRED_OR_NOT_FOUND`, or `IP_MISMATCH`.
- `[stream.js:negotiateSession]` and `[stream.js:fetchPlayV2]` fall back from WebCrypto (`subtle`) to pure-JS P-256 ECDH (`[stream.js:jacMul]`), HKDF-SHA256 (`[stream.js:hkdfSha256]`), HMAC-SHA256 (`[stream.js:hmacSha256]`), and AES-256-GCM (`[stream.js:aes256GcmDecryptJs]`).
- `[stream.js:checkPlaybackLimit]` throws `MovieBoxPlaybackLimitError` on rate-limited or restricted playback responses lacking playable streams.

## Side Effects
- Performs outbound HTTP GET/POST requests via `fetch` and `providerContext.axios` to `https://officialmoviebox.com`.
- Mutates module-level `sessionCache`, `pendingNegotiations`, and `subtleVerified` in `stream.js`.
- Reads `quickDownload`, `downloadQuality`, and `downloadSubtitle` from `providerContext.kvStore`.

## Verification
- Run: `./gradlew testDebugUnitTest`
