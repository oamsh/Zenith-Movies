# internetArchive

## Overview
Internet Archive provider module (`@vega-provider internetArchive`, `@vega-version 1.2`) for querying public-domain and Creative Commons films/TV collections via `archive.org` APIs, classifying movie vs. series items, and matching video/subtitle streams.

## Interface
- `catalog.js:catalog` - Static array of nine Internet Archive `collection:*` filters (`feature_films`, `silent_films`, `SciFi_Horror`, `film_noir`, `classic_tv`, `animationandcartoons`, `short_films`, `movie_trailers`, `prelinger`).
- `catalog.js:genres` - Static array of 13 subject-filtered genres and 6 decade filters (1920s–1970s) scoped to `collection:feature_films`.
- `posts.js:getPosts` - Queries `https://archive.org/advancedsearch.php` for a catalog/genre filter, license setting, and sort order.
- `posts.js:getSearchPosts` - Builds a sanitized `(title OR creator) AND year` query and delegates to `searchItems`.
- `meta.js:getMeta` - Fetches `https://archive.org/metadata/{identifier}`, strips HTML from descriptions via `cheerio`, groups derivative/original video files, and emits either a movie link or season-grouped series links.
- `stream.js:getStream` - Fetches item files, matches `.vtt`/`.srt` subtitle tracks by filename stem, and emits sorted video streams (`mp4`/`m3u8`).
- `settings.js:getSettingsSchema` - Returns descriptors for `licenses`, `sort`, and `quality`.

## Invariants
- All catalog and search queries enforce `mediatype:movies` and apply either `open` (`*publicdomain* OR *creativecommons*`) or `publicDomain` (`*publicdomain*`) license filters from `kvStore`.
- `getWithRetry` retries up to 2 attempts only on network errors, HTTP 429, or HTTP >= 500, and stops immediately on cancellation (`ERR_CANCELED`, `CanceledError`, or `signal.aborted`).
- Files under `.thumbs/` and zero-byte subtitle files are excluded; `.vtt` subtitles take precedence over `.srt` files sharing the same path stem.
- `stream.js:getStream` sorts streams by descending file size when `isDownload` is true, or by proximity to `quality` preference, container rank (`FORMAT_RANK`), and descending height otherwise.

## Side Effects
- Network calls: Issues HTTP GET requests to `https://archive.org/advancedsearch.php` and `https://archive.org/metadata/{identifier}` via `providerContext.axios.get`.
- Storage reads: Reads `providerContext.kvStore` keys `licenses`, `sort`, and `quality`.

## Verification
- Run: `./gradlew testDebugUnitTest`
