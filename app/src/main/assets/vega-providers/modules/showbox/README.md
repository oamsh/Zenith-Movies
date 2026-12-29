# showbox

## Overview
ShowBox / FebBox provider module (`@vega-version 1.8`) that resolves catalog listings, detail metadata, FebBox directory/file listings, and direct MKV quality streams (using either a user-supplied FebBox cookie or a fallback worker endpoint).

## Interface
- `catalog` (`[catalog.js:catalog]`): Static catalog entries (`Home`, `Movies`, `TV Shows`).
- `genres` (`[catalog.js:genres]`): Empty genre array (`[]`).
- `getPosts` (`[posts.js:getPosts]`): Fetches paginated ShowBox movie/TV listings via `[posts.js:posts]`.
- `getSearchPosts` (`[posts.js:getSearchPosts]`): Queries `/search?keyword=...&page=...` via `[posts.js:posts]`.
- `getMeta` (`[meta.js:getMeta]`): Scrapes ShowBox detail metadata, requests `/index/share_link`, and lists FebBox share entries.
- `getEpisodes` (`[episodes.js:getEpisodes]`): Queries FebBox `file_share_list` for non-directory files and formats episode titles.
- `getStream` (`[stream.js:getStream]`): Extracts `.file_quality` stream links from `febbox.com/console/video_quality_list` or `feb.8man.workers.dev`.
- `getSettingsSchema` (`[settings.js:getSettingsSchema]`): Exposes the optional `febboxCookie` text setting.
- Subdirectories: None.

## Invariants
- `[posts.js:getBaseUrl]` and `[meta.js:getBaseUrl]` resolve the `"showbox"` key from `[posts.js:urlsEndpoint]` with a `36e5` ms (1 hour) cache.
- `[posts.js:posts]` retries failed HTTP requests up to 3 attempts unless `signal.aborted` is true.
- `[meta.js:getMeta]` encodes `episodesLink` as `${febKey}&${fileId}` for directory items (`file.is_dir`) and `${febKey}&` for root files, while `[episodes.js:getEpisodes]` splits `url` on `"&"` (`[fileId, febboxId]`), filters out directories (`!file.is_dir`), and encodes episode links as `${fileId}&${epId}`.
- `[stream.js:getStream]` extracts `[, epId] = id.split("&")` (returning `[]` if `epId` is missing) and throws `"Please set cookies in ShowBox provider settings"` if FebBox or the worker returns `code === -1`, `login_required`, or a `"login"` message.

## Side Effects
- HTTP requests via `fetch` (`[posts.js:fetchProviderUrls]`, `[meta.js:fetchProviderUrls]`) and `providerContext.axios` to ShowBox pages, `/index/share_link`, `https://www.febbox.com/file/file_share_list`, `https://www.febbox.com/console/video_quality_list`, and `https://feb.8man.workers.dev/`.
- Reads `"febboxCookie"` from `providerContext.kvStore` in `[stream.js:getStream]`.
- Mutates global cache `providerGlobal.__vegaProviderBaseUrlCache__` / `globalThis.__vegaProviderBaseUrlCache__`.

## Verification
- Run: `./gradlew testDebugUnitTest`
