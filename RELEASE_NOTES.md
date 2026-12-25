### What's New (v1.1.1)
- **OTA-Free Remote Provider Hotfix Engine (`RemoteProviderSyncManager`)**:
  - Syncs verified `<providerId>/*.js` extractor overrides from `providers-manifest.json` on GitHub into internal app storage (`filesDir/remote_providers/<providerId>/`) via startup sync and periodic background WorkManager jobs.
  - Validates HTTPS manifest/module URLs, safe provider/module IDs, SHA-256 checksums, and optional `SHA256withECDSA` signatures with atomic staging-to-active directory swaps and runtime tamper re-verification.
- **Universal Remote JS Provider Overrides & Sandbox Crypto (`VegaProviderSandbox` + `RemoteJsProviderRunner`)**:
  - Updated `MultiProviderResolver` and Settings **Provider Health Inspector** (`Test`) to execute verified remote `extract.js` (`extractStreams`) overrides for any provider ID (with automatic fallback to built-in Kotlin extractors if a remote script errors out).
  - Expanded sandbox `hostCrypto` (`md5`, `sha256`, `hmacMd5`, `hmacSha256`, `aesGcmDecrypt`, `aesCbcDecrypt`, `ecdhP256`, `hkdfSha256`) plus per-stream `cookie`, custom `headers`, and `stripDefaultReferer` flags across CDN probing and ExoPlayer playback.
- **MovieBox Mobile BFF Failover (`MovieBoxMobileBff`)**:
  - Added signed mobile BFF extraction (`/wefeed-mobile-bff/` visitor-login, search, resource, play-info, and captions) with preview/VIP-clip filtering across failover hosts.

### What's Fixed
- **MovieBox Web & CDN HTTP 403 / 429 Issues**: Automatically detects MovieBox H5 `403 Forbidden` blocks (with a 15-minute cooldown), switches seamlessly to MovieBox Mobile BFF streams forwarding `signCookie`, and stops forcing `officialmoviebox.com` `Referer`/`Origin` headers on mobile CDN (`bcdn*`/`ExoPlayerLib`) or `stripDefaultReferer` streams that triggered HTTP 429 failures.
- **MovieBox Health Check Accuracy**: Added a TV series probe fallback (`Mirzapur` S1E1) in `ProviderHealthInspector` when movie-only lookups return preview-only entries.
