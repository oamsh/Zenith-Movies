# MovieBox Web Remote Provider

## Overview
CommonJS remote stream extractor targeting MovieBox Web (`https://officialmoviebox.com` by default) via the WeFeed H5 BFF and Nuxt SSR search pages, with automatic fallback to the signed Android Mobile BFF (`MOBILE_HOSTS`) when H5 yields no 720p-or-better stream.

## Interface
- `[extract.js:extractStreams]`: Async exported entrypoint `extractStreams(args)` accepting `{ title, isTv?, season?, episode?, baseUrl?, providerContext }`. Requires `providerContext.hostCrypto`; returns a URL-deduplicated array of stream objects (`{ url, headers, cookie?, mediaType, mimeType, title, subtitles, serverName, qualityBadge, audioInfo, audioLanguages, isMultiAudio, isDirectFile, stripDefaultReferer }`) sorted by `qualityRank(qualityBadge)` descending then `isDirectFile` descending, or `[]` when `title` is empty or no streams are extracted.

## Invariants
- `[extract.js:extractStreams]`: Throws `Error("hostCrypto unavailable in sandbox context")` if `args?.providerContext?.hostCrypto` is missing. Evaluates up to the top 3 H5 candidates ranked by `[extract.js:scoreCandidates]`; stops H5 iteration early when `stopH5` is true (HTTP 403 on Play v2 with zero download streams) or when HD (`qualityRank >= 4`) is found for both Hindi and Original audio (or only 1 candidate exists). Triggers `[extract.js:extractViaMobileBff]` only when no collected H5 stream has `qualityRank >= 3` (720p+).
- `[extract.js:searchH5Candidates]`: Queries POST `/wefeed-h5api-bff/subject/search` (trying desired `subjectType` 2 for TV or 1 for movie, then 0) and falls back to parsing `__NUXT_DATA__` (`[extract.js:extractNuxtArray]`, `[extract.js:readNuxtVal]`) from `/web/searchResult` and `/newWeb/searchResult`.
- `[extract.js:getPlayV2Session]` and `[extract.js:fetchPlayV2Json]`: Perform ECDH P-256 key exchange, HKDF-SHA256 key derivation, HMAC-SHA256 request signing, and AES-GCM payload decryption. Cached sessions in `playV2Sessions` are reused only while `expiresAt * 1000 > Date.now() + serverTimeOffsetMs + 15000`; requests retry once on `KEY_MISSING`, `KEY_EXPIRED_OR_NOT_FOUND`, or `IP_MISMATCH`, and treat HTTP 403, HTTP 429, or `dataObj.limited === true` as non-retryable stops.
- `[extract.js:fetchH5CandidatePlayAndDownloads]`: Falls back to `fallbackSubjectId`/`fallbackDetailPath` (from Nuxt SSR items) and, for TV, to `(null, null)` season/episode when primary Play v2 has no playable sources (`[extract.js:hasPlayableV2Sources]`); emits H5 streams with `stripDefaultReferer: false`.
- `[extract.js:mobileSignedRequest]` and `[extract.js:extractViaMobileBff]`: Sign Android Mobile BFF requests with `X-tr-signature` (HMAC-MD5 using `GATEWAY_SECRET_B64`), `X-Client-Token`, and `X-Client-Build` (`STOCK_CERT_SHA256`), rotating across `MOBILE_HOSTS` on HTTP 401/403/429/5xx or network error. Requires a visitor token from `/wefeed-mobile-bff/user-api/visitor-login` before querying `/subject-api/search/v2`, `/resource/v2`, `/play-info/v2`, and `/get-ext-captions`; emits mobile streams with `ExoPlayerLib/2.18.7` `User-Agent` and `stripDefaultReferer: true`.
- `[extract.js:isPreviewOrTrapClip]`: Filters out `/preview/` and `/other/` URLs as well as 1–120s clips when expected duration is `<= 0` or `> 300`.

## Side Effects
- Executes outbound HTTP `fetch` requests against H5 endpoints (`/wefeed-h5api-bff/country-code`, `/subject/search`, `/play/crypto/session`, `/subject/play/v2`, `/subject/download`, `/subject/caption`, `/web/searchResult`, `/newWeb/searchResult`) and Mobile BFF hosts (`https://apig.inmoviebox.com`, `https://api6.aoneroom.com`, `https://api.inmoviebox.com`).
- Mutates the module-scoped `playV2Sessions` `Map` (`[extract.js:getPlayV2Session]`, `[extract.js:fetchPlayV2Json]`) and per-invocation host rotation/token refs (`[extract.js:mobileSignedRequest]`, `[extract.js:extractViaMobileBff]`).

## Verification
- Run: `./gradlew testDebugUnitTest`
