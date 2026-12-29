# data\api

## Overview
Provides the TMDB v3 Retrofit HTTP client, immutable response and detail DTOs, release/air-date evaluation helpers, genre matching catalog, hero/home UI mappers, and image/logo/poster selection logic used by the catalog and details layers.

## Interface
- `[TmdbApiService.kt:TmdbApiService]`: Retrofit interface exposing suspend endpoints for movie/TV discovery (`getPopularMovies`, `getTopRatedMovies`, `getTrendingMovies`, `discoverMoviesByGenre`, `discoverMovies`, `discoverMoviesAssistant`, `getTrendingTv`, `getPopularTv`, `discoverTvByGenre`, `discoverTv`, `getNowPlayingMovies`), search (`searchKeywords`, `searchTv`, `searchMovies`, `searchPeople`), person credits (`getPersonCombinedCredits`), details (`getMovieDetails`, `getTvDetails`, `getTvSeasonDetails`), external IDs (`getMovieExternalIds`, `getTvExternalIds`), and images (`getMovieImages`, `getTvImages`), plus `companion object` (`TMDB_API_KEY`, `BASE_URL`, `instance`).
- `[TmdbModels.kt:TmdbReleaseHelper]`: Date and production-status helper (`currentIsoDate`, `isEarlyProductionStatus`, `isFutureDate`, `isTitleUnreleased`, `formatDisplayDate`).
- `[TmdbModels.kt:TmdbPageResponse]`, `[TmdbModels.kt:MovieDto]`, `[TmdbModels.kt:TvDto]`, `[TmdbModels.kt:MovieDetailsDto]`, `[TmdbModels.kt:TvDetailsDto]`, `[TmdbModels.kt:TvSeasonSummaryDto]`, `[TmdbModels.kt:TvSeasonDetailsDto]`, `[TmdbModels.kt:TvEpisodeDto]`: Core paginated, summary, full-detail, season, and episode DTOs with computed URL, certification, release formatting, and unreleased-status properties.
- `[TmdbModels.kt:TmdbImagesDto]`, `[TmdbModels.kt:TmdbImageItemDto]`, `[TmdbModels.kt:GenreDto]`, `[TmdbModels.kt:ProductionCompanyDto]`, `[TmdbModels.kt:ProductionCountryDto]`, `[TmdbModels.kt:CreatorDto]`, `[TmdbModels.kt:CreditsDto]`, `[TmdbModels.kt:CastMemberDto]`, `[TmdbModels.kt:CrewMemberDto]`, `[TmdbModels.kt:ReleaseDatesResponseDto]`, `[TmdbModels.kt:ReleaseDatesResultDto]`, `[TmdbModels.kt:ReleaseDateItemDto]`, `[TmdbModels.kt:ContentRatingsResponseDto]`, `[TmdbModels.kt:ContentRatingItemDto]`, `[TmdbModels.kt:TmdbExternalIdsDto]`: Supporting metadata, media image, cast/crew, certification, and external ID DTOs.
- `[TmdbModels.kt:PersonKnownForDto]`, `[TmdbModels.kt:PersonSearchDto]`, `[TmdbModels.kt:PersonCreditItemDto]`, `[TmdbModels.kt:PersonCombinedCreditsDto]`: Person search and filmography DTOs including `PersonCreditItemDto.toHomeMediaItem()`.
- `[TmdbModels.kt:HomeMediaItem]`, `[TmdbModels.kt:HeroBannerItem]`, `[TmdbModels.kt:toHomeMediaItem]`, `[TmdbModels.kt:toHeroBannerItem]`: Unified Movie/TV presentation models and DTO conversion extensions.
- `[TmdbModels.kt:SearchGenreOption]`, `[TmdbModels.kt:TmdbGenreCatalog]`: Static genre catalog (`ALL_GENRES`) and ranked query matcher (`matchGenres`).
- `[TmdbModels.kt:selectBestLogoUrl]`, `[TmdbModels.kt:selectDetailsPosterUrls]`: Internal image-selection helpers for hero logos and detail poster galleries.
- Subdirectories: None.

## Invariants
- `[TmdbApiService.kt:TmdbApiService.BASE_URL]` is fixed to `"https://api.themoviedb.org/3/"` and `[TmdbApiService.kt:TmdbApiService.TMDB_API_KEY]` delegates to `BuildConfig.TMDB_API_KEY`.
- `[TmdbModels.kt:HomeMediaItem.uniqueKey]` and `[TmdbModels.kt:HeroBannerItem.uniqueKey]` must emit `"tv_<id>"` or `"mv_<id>"` so overlapping numeric TMDB movie and TV IDs never collide.
- `[TmdbModels.kt:MovieDetailsDto.certification]` and `[TmdbModels.kt:TvDetailsDto.certification]` prioritize `"US"` certifications/ratings, falling back to the first non-blank region entry or `"R"` / `"TV-MA"` respectively.
- `[TmdbModels.kt:selectBestLogoUrl]` prefers non-SVG logos and ranks candidates by language (`"en"` > neutral `null`/`""` > `"hi"` > others), aspect ratio (`1.2..6.5`), `voteAverage`, and `voteCount`.
- `[TmdbModels.kt:selectDetailsPosterUrls]` preserves `primaryPosterPath` first, deduplicates normalized image keys, filters non-SVG portrait posters (`aspectRatio in 0.5..0.95` when present) up to `maxCount` (default `8`), and falls back to `fallbackBackdropPath` only when no poster URLs are resolved.
- `[TmdbModels.kt:PersonCreditItemDto.toHomeMediaItem]` returns `null` when `mediaType` is not `"movie"`/`"tv"`, the resolved title is blank, or `posterPath` is null/blank.
- `[TmdbModels.kt:TmdbReleaseHelper]` validates ISO `YYYY-MM-DD` month (`1..12`) and day (`1..31`) bounds and avoids `java.time` for API 24+ compatibility.

## Side Effects
- `[TmdbApiService.kt:TmdbApiService.instance]` lazily constructs a `Retrofit` instance backed by `NetworkClient.defaultOkHttpClient` and `GsonConverterFactory`.
- `[TmdbApiService.kt:TmdbApiService]` suspend methods perform outbound HTTPS GET requests to `api.themoviedb.org`.
- `[TmdbModels.kt:TmdbReleaseHelper.currentIsoDate]` reads the local system clock via `Calendar.getInstance()`.

## Verification
- Run: `./gradlew testDebugUnitTest`
