# kartoons2

## Overview
Toonix / OrangeStream Stremio-addon provider module (`@vega-provider kartoons2`, `@vega-version 1.01`) querying `https://cd2735efc006-orangestream.baby-beamup.club` JSON endpoints for animated shows and movies.

## Interface
- `catalog.js:catalog` - Static array of six `{type}|{catalogId}` filters (`Trending Shows`, `Trending Movies`, `Popular Shows`, `All Shows`, `Popular Movies`, `All Movies`).
- `posts.js:getPosts` - Fetches `/catalog/{type}/{catalogId}[/skip={n}].json` items mapped to `{title, link, image}`.
- `posts.js:getSearchPosts` - Queries `/catalog/{type}/toonix_search/search=...` for both `series` and `movie` in parallel and deduplicates by `link`.
- `meta.js:getMeta` - Fetches `/meta/{type}/{id}.json`, buckets series `videos` by season into `episodesLink` entries, or emits a single movie `directLinks` item.
- `episodes.js:getEpisodes` - Fetches `/meta/{type}/{id}.json`, optionally filters `videos` by `s={season}`, and returns `{title, link, season, episode}` items.
- `stream.js:getStream` - Fetches `/stream/{type}/{id}.json` and normalizes HTTP, HLS, DASH, torrent/magnet, external URLs, request headers, and subtitle tracks.

## Invariants
- Cross-module links encode `{type}::{id}` (with any `v\d+:` prefix stripped from `id`), and series episode filters append `::s={season}` or `::t=all`.
- Catalog and search pagination computes `skip = 100 * Math.max(0, page - 1)` when `page > 1`.
- `stream.js:getStream` rethrows `AbortError`, swallows other errors into `[]`, and filters out streams without a valid `link`.

## Side Effects
- Network calls: Issues HTTP GET requests to `https://cd2735efc006-orangestream.baby-beamup.club/catalog/*`, `/meta/*`, and `/stream/*` via `providerContext.axios.get`.

## Verification
- Run: `./gradlew testDebugUnitTest`
