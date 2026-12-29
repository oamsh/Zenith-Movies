# youtube

## Overview
YouTube provider module (`@vega-version 1.4`) that searches YouTube results HTML (`ytInitialData`), scrapes watch-page video metadata and like/view stats, and resolves HLS/MP4 streams plus VTT captions through YouTube's InnerTube player API.

## Interface
- `catalog` (`[catalog.js:catalog]`): Search-backed catalog feeds (`Trending`, `Music`, `Gaming`, `Movies & Trailers`, `News`, `Documentaries`, `Tech & Science`).
- `genres` (`[catalog.js:genres]`): Search-backed genre feeds (`Podcasts`, `Animation`, `Comedy`, `Education`, `Sports`, `Nature`).
- `getPosts` (`[posts.js:getPosts]`): Searches `youtube.com/results?search_query=...` for the given `filter` (default `"trending"`) and slices 20 items per page.
- `getSearchPosts` (`[posts.js:getSearchPosts]`): Searches `youtube.com/results?search_query=...` for `searchQuery` and slices 20 items per page.
- `getMeta` (`[meta.js:getMeta]`): Scrapes watch-page `ytInitialPlayerResponse`, `ytInitialData`, and meta tags to build a `movie` metadata object with a direct watch link.
- `getStream` (`[stream.js:getStream]`): Queries YouTube InnerTube `/youtubei/v1/player` (`VISIONOS` for HLS, `ANDROID_VR` for MP4), attaches VTT captions, deduplicates URLs, and sorts by download mode and `preferredQuality`.
- `getSettingsSchema` (`[settings.js:getSettingsSchema]`): Exposes `preferredQuality` select options (`auto`, `1080`, `720`, `480`, `360`).
- Subdirectories: None.

## Invariants
- `[meta.js:extractVideoId]` and `[stream.js:extractVideoId]` extract 11-character IDs matching `[a-zA-Z0-9_-]{11}` from YouTube watch/embed/shorts/youtu.be URLs or raw IDs.
- `[posts.js:getPosts]` and `[posts.js:getSearchPosts]` deduplicate `videoRenderer` items per response via `seenIds`, slice with `pageSize = 20`, and fall back to `posts.slice(0, pageSize)` when `(page - 1) * pageSize >= posts.length`.
- `[meta.js:getMeta]` always returns `type: "movie"` and falls back to a minimal `"YouTube Video"` descriptor on error rather than throwing.
- `[stream.js:sortStreams]` prioritizes `mp4` streams when `isDownload` is truthy, prioritizes `m3u8` / `"Multi-Quality"` streams when `isDownload` is falsy, then matches `preferredQuality`, and finally orders by `[stream.js:QUALITY_ORDER]`.
- `[stream.js:extractCaptions]` appends `&fmt=vtt` to caption track `baseUrl` values lacking `fmt=` and labels them `type: "text/vtt"`.

## Side Effects
- HTTP requests via `providerContext.axios` to `https://www.youtube.com`, `https://www.youtube.com/results`, `https://www.youtube.com/watch`, `https://www.youtube.com/youtubei/v1/player`, and `i.ytimg.com` thumbnail URLs.
- Reads and writes `"youtube_visitor_data"` and reads `"preferredQuality"` in `providerContext.kvStore`.

## Verification
- Run: `./gradlew testDebugUnitTest`
