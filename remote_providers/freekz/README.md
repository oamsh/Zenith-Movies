# Freekz Remote Provider

## Overview
CommonJS remote stream extractor for the Freekz / WeFeed H5 BFF provider (`https://h5-api.aoneroom.com/wefeed-h5api-bff`, default host `mzfi.me`). It authenticates an H5 session token, searches for matching movie or TV candidates, fetches streams from encrypted Play v2, legacy Play, and Download endpoints along with captions, and returns quality-ranked stream descriptors.

## Interface
- `[extract.js:extractStreams]`: Async exported entrypoint `extractStreams(args)` accepting `{ title, year?, isTv?, season?, episode?, providerContext }`. Reads `providerContext.hostCrypto` (required) and optional `getBaseUrl`, `kvStore`, and `getCookies` hooks; returns a deduplicated array of stream objects (`{ url, headers, cookie, mediaType, mimeType, title, subtitles, serverName, qualityBadge, audioInfo, audioLanguages, isMultiAudio, isDirectFile, stripDefaultReferer }`) sorted descending by `qualityBadge` resolution, or `[]` when `title` is empty, token acquisition fails, or no candidates match.

## Invariants
- `[extract.js:extractStreams]`: Throws `Error("hostCrypto unavailable in sandbox context")` if `args?.providerContext?.hostCrypto` is missing; resolves `freekz_api` and `freekz_host` via `providerContext.getBaseUrl` when provided, stripping scheme and trailing slashes from `host`.
- `[extract.js:fetchSessionToken]`: Reuses a cached token from `providerContext.kvStore` under `session_token_v1` only when `forceRefresh` is false and `expiresAtMs > Date.now() + 60_000`. Builds `X-Client-Token` as `${epochSec},${md5(reversedEpochSec)}` and probes `country-code`, `vip/brief-info`, `home`, and fallback `aoneroom`/`host` endpoints, falling back to `providerContext.getCookies` if `Set-Cookie` is stripped by an underlying cookie jar.
- `[extract.js:getPlayV2Session]` and `[extract.js:fetchPlayV2Json]`: Require `hostCrypto.ecdhP256`, `hkdfSha256`, `hmacSha256`, and `aesGcmDecrypt`. Cached ECDH/HKDF sessions in `playV2Sessions` are reused only while `expiresAt * 1000 > Date.now() + serverTimeOffsetMs + 15000`; Play v2 requests sign lexicographically sorted query parameters plus `kid`, `requestId`, sign version `"1"`, and clock-offset-adjusted `timestamp`, retrying once on `KEY_MISSING`, `KEY_EXPIRED_OR_NOT_FOUND`, or `IP_MISMATCH`.
- `[extract.js:selectBestCandidates]`: Excludes `subjectType === 6`, enforces sequel-token compatibility via `[extract.js:extractSequelToken]`, requires exact cleaned-title match or `>= 60%` significant-word match, separates originals from dubs (`DUB_HINT_REGEX`), and caps selection to at most 2 originals and 2 dubs.
- `[extract.js:isAdOrTrapClip]` and `[extract.js:isPlayableJsonSource]`: Reject `vipLocked === true`, non-HTTP(S) URLs, `/preview/` or `/other/` URLs, 1–180s clips when expected duration is `<= 0` or `> 300`, and sources with `size` between `1` and `4,999,999` bytes.
- `[extract.js:fetchCandidateStreams]`: For TV, falls back to parameterless `[extract.js:fetchPlayV2Json]` (`se = null, ep = null`) when episode-scoped Play v2 yields no playable sources; merges Play v2, `/subject/play`, and `/subject/download` results with URL deduplication, fetching `/subject/caption` only if download captions are empty, and marks every emitted stream with `stripDefaultReferer: true`.

## Side Effects
- Executes outbound HTTP `fetch` calls in `[extract.js:fetchSessionToken]`, `[extract.js:searchSubjects]`, `[extract.js:getPlayV2Session]`, `[extract.js:fetchPlayV2Json]`, and `[extract.js:fetchCandidateStreams]`.
- Reads, writes, and deletes `session_token_v1` in `providerContext.kvStore` (`[extract.js:fetchSessionToken]`, `[extract.js:persistKvToken]`) and inspects cookies via `providerContext.getCookies` (`[extract.js:readCookieTokenFromContext]`).
- Mutates the module-scoped `playV2Sessions` `Map` (`[extract.js:getPlayV2Session]`, `[extract.js:fetchPlayV2Json]`) and emits `console.warn` diagnostics on token or search failures (`[extract.js:fetchSessionToken]`, `[extract.js:searchSubjects]`).

## Verification
- Run: `./gradlew testDebugUnitTest`
