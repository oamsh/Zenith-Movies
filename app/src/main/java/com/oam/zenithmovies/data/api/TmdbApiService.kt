package com.oam.zenithmovies.data.api

import com.oam.zenithmovies.BuildConfig
import com.oam.zenithmovies.core.network.NetworkClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

interface TmdbApiService {

    @GET("movie/popular")
    suspend fun getPopularMovies(
        @Query("api_key") apiKey: String = TMDB_API_KEY,
        @Query("page") page: Int = 1,
        @Query("region") region: String? = null
    ): TmdbPageResponse<MovieDto>

    @GET("movie/top_rated")
    suspend fun getTopRatedMovies(
        @Query("api_key") apiKey: String = TMDB_API_KEY,
        @Query("page") page: Int = 1
    ): TmdbPageResponse<MovieDto>

    @GET("trending/movie/week")
    suspend fun getTrendingMovies(
        @Query("api_key") apiKey: String = TMDB_API_KEY,
        @Query("page") page: Int = 1
    ): TmdbPageResponse<MovieDto>

    @GET("discover/movie")
    suspend fun discoverMoviesByGenre(
        @Query("api_key") apiKey: String = TMDB_API_KEY,
        @Query("with_genres") genreId: Int,
        @Query("sort_by") sortBy: String = "popularity.desc",
        @Query("page") page: Int = 1,
        @Query("region") region: String? = null,
        @Query("watch_region") watchRegion: String? = null,
        @Query("with_origin_country") withOriginCountry: String? = null,
        @Query("vote_count.gte") voteCountGte: Int? = null
    ): TmdbPageResponse<MovieDto>

    @GET("discover/movie")
    suspend fun discoverMovies(
        @Query("api_key") apiKey: String = TMDB_API_KEY,
        @Query("sort_by") sortBy: String = "popularity.desc",
        @Query("page") page: Int = 1,
        @Query("with_genres") genreId: Int? = null,
        @Query("region") region: String? = null,
        @Query("watch_region") watchRegion: String? = null,
        @Query("with_origin_country") withOriginCountry: String? = null,
        @Query("with_original_language") withOriginalLanguage: String? = null,
        @Query("primary_release_date.gte") primaryReleaseDateGte: String? = null,
        @Query("vote_count.gte") voteCountGte: Int? = null
    ): TmdbPageResponse<MovieDto>

    @GET("discover/movie")
    suspend fun discoverMoviesAssistant(
        @Query("api_key") apiKey: String = TMDB_API_KEY,
        @Query("sort_by") sortBy: String = "popularity.desc",
        @Query("page") page: Int = 1,
        @Query("with_genres") withGenres: String? = null,
        @Query("without_genres") withoutGenres: String? = null,
        @Query("with_origin_country") withOriginCountry: String? = null,
        @Query("with_original_language") withOriginalLanguage: String? = null,
        @Query("primary_release_year") primaryReleaseYear: Int? = null,
        @Query("primary_release_date.gte") primaryReleaseDateGte: String? = null,
        @Query("primary_release_date.lte") primaryReleaseDateLte: String? = null,
        @Query("vote_average.gte") voteAverageGte: Double? = null,
        @Query("vote_count.gte") voteCountGte: Int? = null,
        @Query("vote_count.lte") voteCountLte: Int? = null,
        @Query("with_keywords") withKeywords: String? = null,
        @Query("with_cast") withCast: String? = null,
        @Query("with_crew") withCrew: String? = null,
        @Query("with_people") withPeople: String? = null
    ): TmdbPageResponse<MovieDto>

    @GET("search/keyword")
    suspend fun searchKeywords(
        @Query("api_key") apiKey: String = TMDB_API_KEY,
        @Query("query") query: String,
        @Query("page") page: Int = 1
    ): TmdbPageResponse<GenreDto>

    @GET("trending/tv/week")
    suspend fun getTrendingTv(
        @Query("api_key") apiKey: String = TMDB_API_KEY,
        @Query("page") page: Int = 1
    ): TmdbPageResponse<TvDto>

    @GET("tv/popular")
    suspend fun getPopularTv(
        @Query("api_key") apiKey: String = TMDB_API_KEY,
        @Query("page") page: Int = 1
    ): TmdbPageResponse<TvDto>

    @GET("discover/tv")
    suspend fun discoverTvByGenre(
        @Query("api_key") apiKey: String = TMDB_API_KEY,
        @Query("with_genres") genreId: Int,
        @Query("sort_by") sortBy: String = "popularity.desc",
        @Query("page") page: Int = 1,
        @Query("watch_region") watchRegion: String? = null,
        @Query("with_origin_country") withOriginCountry: String? = null,
        @Query("vote_count.gte") voteCountGte: Int? = null
    ): TmdbPageResponse<TvDto>

    @GET("discover/tv")
    suspend fun discoverTv(
        @Query("api_key") apiKey: String = TMDB_API_KEY,
        @Query("sort_by") sortBy: String = "popularity.desc",
        @Query("page") page: Int = 1,
        @Query("with_genres") genreId: Int? = null,
        @Query("watch_region") watchRegion: String? = null,
        @Query("with_origin_country") withOriginCountry: String? = null,
        @Query("with_original_language") withOriginalLanguage: String? = null,
        @Query("first_air_date.gte") firstAirDateGte: String? = null,
        @Query("vote_count.gte") voteCountGte: Int? = null
    ): TmdbPageResponse<TvDto>

    @GET("search/tv")
    suspend fun searchTv(
        @Query("api_key") apiKey: String = TMDB_API_KEY,
        @Query("query") query: String,
        @Query("page") page: Int = 1
    ): TmdbPageResponse<TvDto>

    @GET("movie/now_playing")
    suspend fun getNowPlayingMovies(
        @Query("api_key") apiKey: String = TMDB_API_KEY,
        @Query("page") page: Int = 1
    ): TmdbPageResponse<MovieDto>

    @GET("search/movie")
    suspend fun searchMovies(
        @Query("api_key") apiKey: String = TMDB_API_KEY,
        @Query("query") query: String,
        @Query("page") page: Int = 1
    ): TmdbPageResponse<MovieDto>

    @GET("search/person")
    suspend fun searchPeople(
        @Query("api_key") apiKey: String = TMDB_API_KEY,
        @Query("query") query: String,
        @Query("page") page: Int = 1
    ): TmdbPageResponse<PersonSearchDto>

    @GET("person/{person_id}/combined_credits")
    suspend fun getPersonCombinedCredits(
        @Path("person_id") personId: Int,
        @Query("api_key") apiKey: String = TMDB_API_KEY
    ): PersonCombinedCreditsDto

    @GET("movie/{movie_id}")
    suspend fun getMovieDetails(
        @Path("movie_id") movieId: Int,
        @Query("api_key") apiKey: String = TMDB_API_KEY,
        @Query("append_to_response") appendToResponse: String = "credits,similar,recommendations,release_dates,images",
        @Query("include_image_language") includeImageLanguage: String = "en,hi,null"
    ): MovieDetailsDto

    @GET("movie/{movie_id}/external_ids")
    suspend fun getMovieExternalIds(
        @Path("movie_id") movieId: Int,
        @Query("api_key") apiKey: String = TMDB_API_KEY
    ): TmdbExternalIdsDto

    @GET("tv/{tv_id}")
    suspend fun getTvDetails(
        @Path("tv_id") tvId: Int,
        @Query("api_key") apiKey: String = TMDB_API_KEY,
        @Query("append_to_response") appendToResponse: String = "credits,similar,recommendations,content_ratings,images",
        @Query("include_image_language") includeImageLanguage: String = "en,hi,null"
    ): TvDetailsDto

    @GET("tv/{tv_id}/season/{season_number}")
    suspend fun getTvSeasonDetails(
        @Path("tv_id") tvId: Int,
        @Path("season_number") seasonNumber: Int,
        @Query("api_key") apiKey: String = TMDB_API_KEY
    ): TvSeasonDetailsDto

    @GET("tv/{tv_id}/external_ids")
    suspend fun getTvExternalIds(
        @Path("tv_id") tvId: Int,
        @Query("api_key") apiKey: String = TMDB_API_KEY
    ): TmdbExternalIdsDto

    @GET("movie/{movie_id}/images")
    suspend fun getMovieImages(
        @Path("movie_id") movieId: Int,
        @Query("api_key") apiKey: String = TMDB_API_KEY,
        @Query("include_image_language") includeImageLanguage: String = "en,hi,null"
    ): TmdbImagesDto

    @GET("tv/{tv_id}/images")
    suspend fun getTvImages(
        @Path("tv_id") tvId: Int,
        @Query("api_key") apiKey: String = TMDB_API_KEY,
        @Query("include_image_language") includeImageLanguage: String = "en,hi,null"
    ): TmdbImagesDto

    companion object {
        val TMDB_API_KEY: String get() = BuildConfig.TMDB_API_KEY
        const val BASE_URL = "https://api.themoviedb.org/3/"

        val instance: TmdbApiService by lazy {
            Retrofit.Builder()
                .baseUrl(BASE_URL)
                .client(NetworkClient.defaultOkHttpClient)
                .addConverterFactory(GsonConverterFactory.create())
                .build()
                .create(TmdbApiService::class.java)
        }
    }
}
