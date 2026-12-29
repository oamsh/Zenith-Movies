# kartoons

## Overview
Kartoons provider module (`@vega-provider kartoons`, `@vega-version 1.10`) backed by `https://api.kartoons.to/api/cloudstream`, implementing WebView device-code account linking, JSON catalog/meta/episode queries, and AES-CBC/AES-GCM HLS stream decryption.

## Interface
- `catalog.js:catalog` - Triggers `initializeKartoons` device-code linking if no session token is stored, then returns four catalog filters (`Latest Shows`, `Latest Movies`, `Popular Shows`, `Popular Movies`).
- `posts.js:getPosts` - Fetches paginated `/catalog/show` and `/catalog/movie` items from `API_BASE`.
- `posts.js:getSearchPosts` - Queries `/search?q=...` for `page === 1` (returns `[]` for `page > 1`).
- `meta.js:getMeta` - Resolves movie or show ID/slug via `/movie/{id}` or `/show/{id}` and returns metadata with season `episodesLink` payloads or a movie direct link.
- `episodes.js:getEpisodes` - Fetches `/show/{showId}/season/{seasonSlug}/episodes` and returns JSON-serialized episode links.
- `stream.js:getStream` - Fetches `/movie/{id}/links` or `/episode/{id}/links`, AES-256-CBC decrypts URLs/subtitles, and resolves `*.workers.dev/playlist/` HLS manifests containing `enc2:` AES-256-GCM variant URLs.
- `settings.js:getSettingsSchema` - Runs `applyCredentialReset` and returns the `kartoons_clear_credentials` toggle setting.

## Invariants
- All `API_BASE` (`https://api.kartoons.to/api/cloudstream`) calls via `withKartoonsAuth` inject `?token=...` from `kartoons_device_session`, strip `Authorization`/`User-Agent`, and delete `kartoons_device_session` on HTTP 401 or `auth_required`/`authRequired`.
- `catalog.js:getSession` deduplicates concurrent login flows per `providerContext` using `WeakMap` `pendingSessions` and validates 6-character alphanumeric codes against expiry and `/device/status`.
- `stream.js:resolveWorkerPlaylist` enforces `depth <= 3`, loop prevention (`visited` Set), `#EXTM3U` validation, and fails if encrypted `enc2:` `#EXT-X-MEDIA` tracks are present.

## Side Effects
- Network calls: Requests `https://api.kartoons.to/api/cloudstream/*` and `*.workers.dev/playlist/*` via `providerContext.axios`.
- Interactive verification: Opens WebView to `https://kartoons.to/login` with injected polling script (`deviceLoginScript`) during `catalog.js:catalog`.
- State/Storage mutations: Reads/writes/deletes `providerContext.kvStore` (`kartoons_device_session`, `kartoons_clear_credentials`, `kartoons_auth_session`, `kartoons_challenge_token`) and mutates `pendingSessions` `WeakMap`.

## Verification
- Run: `./gradlew testDebugUnitTest`
