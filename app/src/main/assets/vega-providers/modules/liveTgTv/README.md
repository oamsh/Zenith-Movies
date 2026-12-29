# liveTgTv

## Overview
Vega provider module (`@vega-provider liveTgTv`, `@vega-version 1.6`) that provides live TV channel catalogs, search, metadata, and HLS/DASH/MP4 stream resolution (including ClearKey DRM) backed by `https://livetgtv.lovable.app`.

## Interface
- `[catalog.js:catalog]`: Async function returning `All Channels` (`filter: "all"`) followed by sorted `group:<encoded>` category filters derived from `[catalog.js:channels]`.
- `[posts.js:getPosts]`: Paginates channel cards (40 per page) optionally filtered by `group:` (`[posts.js:list]`).
- `[posts.js:getSearchPosts]`: Filters channels by case-insensitive title substring match (`[posts.js:list]`).
- `[meta.js:getMeta]`: Resolves `livetgtv://channel/` links (`[meta.js:channelId]`), proxies channel logos through `https://wsrv.nl/` (`[meta.js:channelImage]`), and returns live TV metadata.
- `[stream.js:getStream]`: Fetches channel detail JSON or M3U playlist fallback (`[stream.js:loadChannelSources]`), validates ClearKey DRM (`[stream.js:sourceDrm]`), deduplicates stream fingerprints, and excludes DRM streams when `isDownload` is true.

## Invariants
- Channel links must start with `livetgtv://channel/` (`[meta.js:channelId]`, `[stream.js:channelId]`) and encode `${rawId}:${normalizedTitle}` identifiers.
- `[catalog.js:channels]`, `[meta.js:channels]`, and `[posts.js:channels]` cache channel metadata in `providerContext.kvStore` under `"channelMetadataV1"` with a `3e5` ms (5-minute) TTL, falling back from `/api/public/channels` (`[catalog.js:parseChannelsApi]`) to `/api/public/playlist.m3u` (`[catalog.js:parsePlaylist]`).
- `[stream.js:buildSourceUrl]` parses pipe-delimited inline headers (`url|Header=Value`) and copies `__hdnea__` query tokens from `*.cdn.jio.com` URLs into `Cookie` headers.
- `[stream.js:sourceDrm]` accepts only `clearkey` / `org.w3.clearkey` license types with 32-hex-character `keyId:key` pairs (`[stream.js:applyDrmProperties]`).

## Side Effects
- `[catalog.js:requestBuffer]`, `[meta.js:requestBuffer]`, `[posts.js:requestBuffer]`, and `[stream.js:requestBuffer]` perform cache-busted (`_vega_refresh`) `arraybuffer` HTTP GET requests via `providerContext.axios` to `https://livetgtv.lovable.app`.
- `[catalog.js:channels]`, `[meta.js:channels]`, and `[posts.js:channels]` read and write `"channelMetadataV1"` in `providerContext.kvStore`.

## Verification
- Run: `./gradlew testDebugUnitTest`
