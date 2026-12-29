# ZxcStream Remote Provider

## Overview
CommonJS remote stream extractor for ZxcStream (`https://zxcstream.cc` by default), querying its encrypted token-gated server endpoints (`orion`, `ursa`, `atlas`), fetching Vidstuck/VDRK subtitles, decrypting stream links, and verifying DASH/HLS/progressive playability before returning sorted stream descriptors.

## Interface
- `[extract.js:extractStreams]`: Async exported entrypoint `extractStreams(args)` accepting `{ tmdbId, isTv?, season?, episode?, year?, title?, imdbId?, baseUrl?, providerContext }`. Requires positive `tmdbId` and `providerContext.hostCrypto`; returns a URL-deduplicated array of verified stream objects (`{ url, headers, mediaType, mimeType, title, subtitles, serverName, qualityBadge, audioInfo, audioLanguages, isMultiAudio, isDirectFile, stripDefaultReferer }`) sorted by Hindi audio presence first, then `qualityRank(qualityBadge)` descending, then `isDirectFile` descending (or `[]` if `tmdbId <= 0` or no playable links resolve).

## Invariants
- `[extract.js:extractStreams]`: Returns `[]` immediately when `Number(args?.tmdbId) <= 0`; throws `Error("hostCrypto unavailable in sandbox context")` when `args?.providerContext?.hostCrypto` is missing.
- `[extract.js:queryZxcServer]` and `[extract.js:cryptoJsEncrypt]`: Encrypt request metadata (`id`, `media_type`, `path`, and TV `season`/`episode`) using OpenSSL/CryptoJS-compatible `Salted__` AES-256-CBC PKCS7 (`[extract.js:evpBytesToKey]`, `[extract.js:aes256CbcEncryptPkcs7]`) with `CRYPTO_PASSPHRASE` and rotated `FIELD_MAP` keys (`F_*`), posting to `/backend_/gay` (3800 ms timeout) to obtain `ts`/`token` before requesting `/backend_/sources/${srv}` (4500 ms timeout) across `ZXC_SERVERS` (`["orion", "ursa", "atlas"]`).
- `[extract.js:parseSourcesEnvelope]` and `[extract.js:cryptoJsDecrypt]`: Decrypt `links[].link`/`url` values supporting both `v3_` prefix and `Salted__` OpenSSL envelopes via `hostCrypto.aesCbcDecrypt`, resolving relative URIs against `backendHost` and discarding non-HTTP(S) results.
- `[extract.js:extractStreams]`: Issues follow-up requests for up to 2 non-original dubs in `PREFERRED_DUB_PRIORITY` (`["hi", "en", "ta", "te"]`) against the server that reported each dub; deduplicates signed `.mp4`/`.mkv` links by `canonicalUrl|audioCode|qualityBadge`.
- `[extract.js:fetchSubtitles]` and `[extract.js:mergeSubs]`: Queries Vidstuck (`https://vidstuck.cc/backend/techies` and `/backend/subtitle`, 4000 ms timeouts) first and falls back to `https://sub.vdrk.site/v2` (2500 ms timeout). `[extract.js:extractStreams]` races `subsPromise` against a 1500 ms timeout and merges unique subtitle URLs up to a cap of 80 entries.
- `[extract.js:verifyAndBuildStreams]`, `[extract.js:parseHlsMaster]`, and `[extract.js:probeProgressivePlayable]`: Probes DASH (`.mpd`) and progressive URLs with a `Range: bytes=0-0` GET (4500 ms timeout, rejecting non-200/206 or `text/html`), fetches HLS playlists (5000 ms timeout) expanding multi-variant master playlists without `TYPE=AUDIO` into per-quality entries, omits `Referer` for `hakunaymatata.com` URLs (`[extract.js:buildMediaHeaders]`) to avoid HTTP 429, and emits all streams with `stripDefaultReferer: true`.

## Side Effects
- Executes outbound HTTP `fetch` calls (with timer cancellation in `[extract.js:fetchWithTimeout]`) to `zxcBase` (`/backend_/gay`, `/backend_/sources/*`), `https://vidstuck.cc` (`/backend/techies`, `/backend/subtitle`), `https://sub.vdrk.site/v2`, and target media/HLS URLs for playlist inspection and `Range: bytes=0-0` probing.
- Reads random bytes via `crypto.getRandomValues` (falling back to `Math.random`) to generate 8-byte OpenSSL encryption salts (`[extract.js:randomSaltBytes]`).

## Verification
- Run: `./gradlew testDebugUnitTest`
