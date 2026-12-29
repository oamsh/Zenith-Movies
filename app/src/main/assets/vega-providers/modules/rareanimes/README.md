# rareanimes

## Overview
RareAnimes provider module (`@vega-version 1.0`) for scraping anime listings, series/movie metadata, multi-hop iframe episode embeds, and HubCloud/Gofile streams with Cinemeta metadata enrichment.

## Interface
- `catalog` (`[catalog.js:catalog]`): Catalog tabs (`Trending` with `home/`, `Series` with `?s=series`).
- `getPosts` (`[posts.js:getPosts]`): Fetches paginated category/listing cards via `[posts.js:fetchPosts]`.
- `getSearchPosts` (`[posts.js:getSearchPosts]`): Searches anime posts via `?s=` using `[posts.js:fetchPosts]`.
- `getMeta` (`[meta.js:getMeta]`): Scrapes title, synopsis, thumbnail, IMDb ID, episode/movie server links, and overlays Cinemeta metadata.
- `getEpisodes` (`[episodes.js:getEpisodes]`): Extracts episode embed URLs across two iframe levels (`[episodes.js:resolveEpisodeStream]`) and enriches metadata from Cinemeta when `cinemetaMeta` hash context is present.
- `getStream` (`[stream.js:getStream]`): Unwraps `codedew.com/zipper` / `ad_done` shortlink chains and extracts downloadable/playable streams via `[stream.js:hubcloudExtractor]`.
- Subdirectories: None.

## Invariants
- `[posts.js:getBaseUrl]` and `[meta.js:getBaseUrl]` resolve the `"RareAnimes"` key from `[posts.js:urlsEndpoint]` with a `36e5` ms (1 hour) cache (`[posts.js:cacheTtl]`).
- `[posts.js:fetchPosts]` caps output at 100 items (`catalog.slice(0, 100)`), enforces `aspectRatio: 16/9` and `borderRadius: 8`, and deduplicates by resolved `link`.
- `[meta.js:getMeta]` only accepts server links containing `"codedew.com/zipper"` or `"hubcloud"`, matches server labels against `[meta.js:SERVER_DEFS]`, and orders audio tracks by `[meta.js:PREFERRED_LANG_ORDER]`.
- `[episodes.js:getEpisodes]` strips `#cinemetaMeta=...` before requesting the target URL (`[episodes.js:readCinemetaContext]`) and enriches episode thumbnails/descriptions only when episode numbers map 1-to-1 without duplicates (`[episodes.js:enrichCinemetaEpisodes]`).
- `[stream.js:getStream]` performs at most `MAX_HOPS = 6` redirect hops, sleeping `5500` ms (`[stream.js:sleep]`) between intermediate zipper hops, and throws/returns `[]` on `AbortError`.
- `[stream.js:hubcloudExtractor]` sorts extracted links according to `isDownload` and `[kvStore]` preferences (`rareanimes_preferredDownloadServer` or `preferredDownloadServer`).

## Side Effects
- HTTP requests via `fetch` (`[posts.js:fetchProviderUrls]`, `[meta.js:fetchProviderUrls]`, `[stream.js:hubcloudExtractor]`) and `providerContext.axios` to RareAnimes, `v3-cinemeta.strem.io`, `api.themoviedb.org`, `codedew.com`, HubCloud/VCloud hosts, Pixeldrain, `api.gofile.io`, and `https://gofile.io/js/wt.obf.js`.
- Dynamic evaluation of remote obfuscated JS via `new Function(...)` on `wt.obf.js` (`[stream.js:getOrFetchGenerateWT]`).
- Interactive WAF WebView prompt via `providerContext.openWebView` on HTTP 403 in `[stream.js:hubcloudExtractor]`.
- Reads, writes, and deletes `"gofile_account_token"` and reads `"rareanimes_preferredDownloadServer"` / `"preferredDownloadServer"` in `providerContext.kvStore`.
- Mutates global caches on `providerGlobal` / `globalThis` (`__vegaProviderBaseUrlCache__`, `__vegaCinemetaCache__`) and module-level Gofile caches (`[stream.js:cachedAccountToken]`, `[stream.js:cachedGenerateWT]`, `[stream.js:cachedWTTime]`).

## Verification
- Run: `./gradlew testDebugUnitTest`
