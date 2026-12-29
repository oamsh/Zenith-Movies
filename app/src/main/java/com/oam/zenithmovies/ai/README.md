# AI Engine (`com.oam.zenithmovies.ai`)

## Overview
On-device intelligence, reinforcement-learning stream selection, and real-time GPU/UI video enhancement components. Operates locally without external AI APIs, providing multi-signal title recommendations (`OnDeviceRecommendationEngine`), per-network multi-armed bandit stream mirror ranking (`StreamBanditPicker`), and AMD FidelityFX CAS-inspired video sharpening plus real-time Cinema Ambilight edge glow (`VideoShaderEnhancer`).

## Interface
- `[OnDeviceRecommendationEngine.kt:MoodVibe]`, `[OnDeviceRecommendationEngine.kt:TimeMoodWindow]` — Mood presets (`AUTO`, `CHILL`, `ADRENALINE`, `MIND_BENDING`, `HEARTFELT`, `DARK_THRILLS`) and time-of-day prior genre windows (`MORNING`, `AFTERNOON`, `EVENING`, `LATE_NIGHT`, `WEEKEND`).
- `[OnDeviceRecommendationEngine.kt:UserAffinitySignal]`, `[OnDeviceRecommendationEngine.kt:RecommendedTitle]`, `[OnDeviceRecommendationEngine.kt:BecauseYouWatchedSection]` — Domain models for user taste signals, scored items, and anchor-based recommendation rows.
- `[OnDeviceRecommendationEngine.kt:OnDeviceRecommendationScorer]` — Pure JVM scorer exposing `canonicalGenreIds`, `resolveTimeMoodWindow`, `cleanTitleForSearch`, `extractKeywords`, `parseReleaseYear`, `buildBecauseYouWatchedSection`, and `rankRecommendations`.
- `[OnDeviceRecommendationEngine.kt:OnDeviceRecommendationEngine]` — Thread-safe singleton (`getInstance`) exposing `signalRevisionFlow`, `recordInteraction`, `recordMovieDetailsInteraction`, `recordTvDetailsInteraction`, `recordWatchProgressSignal`, `enrichMissingSignalsInBackground`, `currentTimeMoodWindow`, `buildBecauseYouWatchedSection`, and `buildRecommendations`.
- `[StreamBanditPicker.kt:BanditNetworkType]`, `[StreamBanditPicker.kt:BanditArmStats]` — Network classifications (`WIFI`, `CELLULAR`, `OTHER`) and arm telemetry state.
- `[StreamBanditPicker.kt:StreamBanditMath]` — Pure UCB1 + EWMA latency/rebuffer math (`buildArmId`, `storageKey`, `computeStartupReward`, `computeRebufferPenalty`, `computeUcb1Score`, `computeArbiterBonusPoints`).
- `[StreamBanditPicker.kt:StreamBanditPicker]` — Singleton (`getInstance`) exposing `detectCurrentNetworkType`, `recordStartupSuccess`, `recordRebuffer`, `recordFailure`, `getScoreForStream`, `getArbiterBonusPoints`, `getArmStatsSnapshot`, and `resetLearnedStats`.
- `[VideoShaderEnhancer.kt:VideoSharpenLevel]`, `[VideoShaderEnhancer.kt:CinemaAmbilightLevel]`, `[VideoShaderEnhancer.kt:AmbilightEdgeColors]` — Shader intensity presets and sampled border color model.
- `[VideoShaderEnhancer.kt:VideoShaderMath]` — AGSL (`CAS_AGSL_SHADER`) and OpenGL ES 2.0 (`CAS_GL_VERTEX_SHADER`, `CAS_GL_FRAGMENT_SHADER`) shaders, plus `extractAmbilightEdges`, `boostCinemaGlowColor` (internal), and `smoothAmbilightEdges`.
- `[VideoShaderEnhancer.kt:CasSharpenGlEffect]` — Media3 `GlEffect` for API 24–32 (`isNoOp`, `toGlShaderProgram`).
- `[VideoShaderEnhancer.kt:VideoShaderEnhancer]` — Hardware capability & rendering helpers (`SAMPLE_GRID_WIDTH`, `SAMPLE_GRID_HEIGHT`, `supportsInstantSurfaceShader`, `buildMedia3Effects`, `applySurfaceSharpenEffect`, `sampleTextureViewEdges`).
- `[VideoShaderEnhancer.kt:CinemaAmbilightGlowBackdrop]`, `[VideoShaderEnhancer.kt:CinemaAmbilightEdgeBloomOverlay]`, `[VideoShaderEnhancer.kt:VideoAiEnhancementsDialog]` — Compose UI overlays and settings dialog.

## Invariants
- `[OnDeviceRecommendationEngine.kt:OnDeviceRecommendationEngine]` — Stored signals are capped at `MAX_STORED_SIGNALS` (150) sorted by descending `timestampMs`; legacy v1 signals (`enrichmentVersion < CURRENT_ENRICHMENT_VERSION`, where `CURRENT_ENRICHMENT_VERSION = 2`) have their `seededCandidates` purged and `hasDetailedEnrichment` reset on load so v2 cultural-context enrichment re-runs cleanly; `enrichMissingSignalsInBackground` serializes concurrent enrichment via `enrichMutex` and skips keys already in `attemptedEnrichKeys`.
- `[OnDeviceRecommendationEngine.kt:OnDeviceRecommendationScorer]` — `rankRecommendations` excludes items without `posterPath` or present in `excludeUniqueKeys`, merges duplicate items preserving richer `genreIds` and `originalLanguage`, and applies MMR re-ranking with `lambda = 0.80`; `buildBecauseYouWatchedSection` requires at least 3 candidates (`candidates.size >= 3`) to return a section and filters out non-scripted genres (`10763`, `10764`, `10767`) unless the anchor itself has them.
- `[StreamBanditPicker.kt:StreamBanditPicker]` — `local` provider streams (`providerId` equals `"local"`, case-insensitive) are never recorded in bandit stats; `recordRebuffer` ignores stalls shorter than 350ms; `pulls` is capped at 25 with exponential decay (`rewardSum * 0.94` on success, `0.88` on failure); persisted arms are bounded to `MAX_TRACKED_ARMS` (120).
- `[StreamBanditPicker.kt:StreamBanditMath]` — Unpulled or null arms return `PRIOR_SCORE` (`0.62`) for `computeUcb1Score` and `0` for `computeArbiterBonusPoints`; arbiter bonus points ramp linearly over the first 4 pulls and are clamped to `[-520, 420]`.
- `[VideoShaderEnhancer.kt:VideoShaderEnhancer]` — `buildMedia3Effects` returns an empty list on API 33+ (`supportsInstantSurfaceShader() == true`) because sharpening is applied directly on `TextureView` via `RenderEffect.createRuntimeShaderEffect` in `applySurfaceSharpenEffect`, preventing double-sharpening or ExoPlayer restarts.
- `[VideoShaderEnhancer.kt:VideoShaderMath]` — `extractAmbilightEdges` scans up to 30% vertically and 22% horizontally (luma threshold `16`) to skip letterbox/pillarbox black bars; `boostCinemaGlowColor` forces near-black pixels (`peak < 14`) to `0xFF000000`.

## Side Effects
- `[OnDeviceRecommendationEngine.kt:OnDeviceRecommendationEngine]` — Reads/writes `SharedPreferences` (`"zenith_on_device_rec_v1"`, key `"user_affinity_signals"`), mutates `_signalRevisionFlow`, reads `WatchProgressRepository`, and issues TMDB network lookups via `MovieRepository` (`searchTv`, `searchMovies`, `getTvDetails`, `getMovieDetails`, `findSmartSimilarSeeds`) during `enrichMissingSignalsInBackground`.
- `[StreamBanditPicker.kt:StreamBanditPicker]` — Reads/writes `SharedPreferences` (`"zenith_stream_bandit_rl_v1"`, key `"bandit_arms_json"`) and queries `ConnectivityManager` (`CONNECTIVITY_SERVICE`) for active network transport capabilities.
- `[VideoShaderEnhancer.kt:VideoShaderEnhancer]` — Mutates `View.setRenderEffect` and view tag `0x5A454E53` on API 33+, captures bitmaps from `TextureView.getBitmap`, and allocates/deletes OpenGL ES 2.0 `GlProgram` resources in `CasSharpenGlShaderProgram`.
- `[VideoShaderEnhancer.kt:VideoAiEnhancementsDialog]` — Triggers tactile feedback via `ZenithHaptics.click` and `ZenithHaptics.tick`.

## Verification
- Run: `./gradlew testDebugUnitTest`
