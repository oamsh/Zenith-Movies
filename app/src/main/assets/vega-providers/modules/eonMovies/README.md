# eonMovies

## Overview
EonMovies provider module (`@vega-provider eonMovies`, `@vega-version 1.18`) for browsing and searching EonMovies catalogs, parsing `.dl-row` download links, and resolving Dotflix and HubCloud streams.

## Interface
- `catalog.js:catalog` - Static array of six categories (`Latest`, `Bollywood`, `Hollywood`, `South Indian`, `Web Series`, `Netflix`).
- `catalog.js:genres` - Empty genre array (`[]`).
- `posts.js:getPosts` - Fetches `/?action=&page=...&name=&category=...` and parses `.image-container` cards.
- `posts.js:getSearchPosts` - Fetches `/?action=search&page=...&name=...` and parses `.image-container` cards.
- `meta.js:getMeta` - Scrapes `og:title`, `#heroBackdrop`, `.overview-text`, genre/meta pills, and `.dl-row` `/dl/` download links with formatted season titles.
- `stream.js:getStream` - Recursively follows `/dl/` redirects and extracts Dotflix (`/share/{code}`) or HubCloud (`/drive/`) stream URLs, deduplicated by `link`.
- `settings.js:getSettingsSchema` - Returns descriptors for `eonMovies_quickDownload` and `eonMovies_preferredDownloadServer`.

## Invariants
- Base URL resolution reads key `"eonMovies"` from `urls.json`.
- `stream.js:getStream` bounds recursive mirror traversal (`depth <= 5`), redirect following (5 hops in `followDownloadLink` and `resolveDotflixShareUrl`), and verifies Dotflix share redirects preserve the requested `sharingCode`.
- `stream.js:extractDotflixStream` tries Dotflix JSON APIs first, falls back to Next.js Server Actions (`resolveProxyDownload`, `getDriveUrl` + `dotflix.pobmovie0301.workers.dev/api/generate-link`), and dynamically scrapes static JS chunks for updated action IDs if cached IDs fail.

## Side Effects
- Network calls: Fetches `urls.json` (`fetch`), EonMovies pages, Dotflix share/API/chunk endpoints, `dotflix.pobmovie0301.workers.dev`, HubCloud, and Gofile (`api.gofile.io`, `wt.obf.js`) via `providerContext.axios` and `fetch`.
- Interactive verification: Invokes `providerContext.openWebView` on HubCloud HTTP 403 WAF responses.
- State/Storage mutations: Reads/writes/deletes `providerContext.kvStore` (`eonMovies_quickDownload`, `eonMovies_preferredDownloadServer`, `preferredDownloadServer`, `dotflix_proxy_action`, `dotflix_drive_action`, `gofile_account_token`), updates module variables (`cachedProxyAction`, `cachedDriveAction`, `cachedAccountToken`, `cachedGenerateWT`, `cachedWTTime`), and caches `urls.json` on `(providerGlobal || globalThis).__vegaProviderBaseUrlCache__`.

## Verification
- Run: `./gradlew testDebugUnitTest`
