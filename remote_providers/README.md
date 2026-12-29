# Remote Providers

## Overview
Remote JavaScript stream extractor plugins hosted outside the Android APK and executed inside a sandboxed JS runtime that supplies `providerContext.hostCrypto` and `fetch`. Each provider directory contains a self-contained CommonJS `extract.js` module exporting `extractStreams(args)`.

## Subdirectories & Boundaries
- `freekz`: [./freekz/README.md](./freekz/README.md) - WeFeed H5 BFF (`h5-api.aoneroom.com` / `mzfi.me`) extractor supporting KV-cached session tokens, ECDH/HKDF/AES-GCM Play v2, legacy Play/Download endpoints, and multi-language dub selection.
- `moviebox_web`: [./moviebox_web/README.md](./moviebox_web/README.md) - MovieBox Web (`officialmoviebox.com`) H5/Nuxt SSR extractor with ECDH/AES-GCM Play v2 and signed Android Mobile BFF (`MOBILE_HOSTS`) fallback.
- `zxcstream`: [./zxcstream/README.md](./zxcstream/README.md) - ZxcStream (`zxcstream.cc`) TMDB-keyed extractor using OpenSSL AES-256-CBC request/link crypto across `orion`/`ursa`/`atlas`, Vidstuck/VDRK subtitles, and HLS/Range playability verification.
