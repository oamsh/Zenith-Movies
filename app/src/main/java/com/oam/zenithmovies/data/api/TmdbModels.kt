package com.oam.zenithmovies.data.api

import com.google.gson.annotations.SerializedName
import java.util.Calendar
import java.util.Locale

/**
 * Helper for determining release/air status and formatting TMDB release dates.
 * Thread-safe across UI and background threads and compatible with API 24+.
 */
object TmdbReleaseHelper {
    private val EARLY_PRODUCTION_STATUSES = setOf(
        "rumored",
        "planned",
        "in production"
    )

    private val UNRELEASED_STATUSES = setOf(
        "rumored",
        "planned",
        "in production",
        "post production"
    )

    private val ISO_DATE_REGEX = Regex("""^(\d{4})-(\d{2})-(\d{2})""")
    private val YEAR_ONLY_REGEX = Regex("""^(\d{4})$""")
    private val MONTH_NAMES = arrayOf(
        "Jan", "Feb", "Mar", "Apr", "May", "Jun",
        "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
    )

    fun currentIsoDate(): String {
        val cal = Calendar.getInstance()
        return String.format(
            Locale.US,
            "%04d-%02d-%02d",
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        )
    }

    fun isEarlyProductionStatus(status: String?): Boolean {
        val norm = status?.trim()?.lowercase(Locale.US) ?: return false
        return norm in EARLY_PRODUCTION_STATUSES
    }

    fun isFutureDate(dateStr: String?, todayIso: String = currentIsoDate()): Boolean {
        val raw = dateStr?.trim()?.takeIf { it.isNotBlank() } ?: return false
        val dateMatch = ISO_DATE_REGEX.find(raw)
        if (dateMatch != null) {
            val month = dateMatch.groupValues[2].toIntOrNull() ?: return false
            val day = dateMatch.groupValues[3].toIntOrNull() ?: return false
            if (month !in 1..12 || day !in 1..31) return false
            return dateMatch.value > todayIso
        }
        val yearOnly = YEAR_ONLY_REGEX.matchEntire(raw)?.groupValues?.get(1)?.toIntOrNull()
        val todayYear = todayIso.take(4).toIntOrNull()
        if (yearOnly != null && todayYear != null) {
            return yearOnly > todayYear
        }
        return false
    }

    fun isTitleUnreleased(
        status: String?,
        releaseDate: String?,
        todayIso: String = currentIsoDate()
    ): Boolean {
        val normStatus = status?.trim()?.lowercase(Locale.US)
        if (normStatus != null && normStatus in UNRELEASED_STATUSES) {
            return true
        }
        return isFutureDate(releaseDate, todayIso)
    }

    fun formatDisplayDate(dateStr: String?): String? {
        val raw = dateStr?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val match = ISO_DATE_REGEX.find(raw) ?: return YEAR_ONLY_REGEX.matchEntire(raw)?.value
        val year = match.groupValues[1]
        val month = match.groupValues[2].toIntOrNull() ?: return raw
        val day = match.groupValues[3].toIntOrNull() ?: return raw
        if (month !in 1..12 || day !in 1..31) return raw
        return "${MONTH_NAMES[month - 1]} $day, $year"
    }
}

data class TmdbPageResponse<T>(
    val page: Int,
    val results: List<T>,
    @SerializedName("total_pages") val totalPages: Int,
    @SerializedName("total_results") val totalResults: Int
)

data class MovieDto(
    val id: Int,
    val title: String,
    val overview: String?,
    @SerializedName("poster_path") val posterPath: String?,
    @SerializedName("backdrop_path") val backdropPath: String?,
    @SerializedName("release_date") val releaseDate: String?,
    @SerializedName("vote_average") val voteAverage: Double,
    @SerializedName("vote_count") val voteCount: Int,
    @SerializedName("genre_ids") val genreIds: List<Int>? = null
) {
    val fullPosterUrl: String?
        get() = posterPath?.let { "https://image.tmdb.org/t/p/w500$it" }

    val fullBackdropUrl: String?
        get() = backdropPath?.let { "https://image.tmdb.org/t/p/w1280$it" }
}

data class TvDto(
    val id: Int,
    val name: String,
    val overview: String?,
    @SerializedName("poster_path") val posterPath: String?,
    @SerializedName("backdrop_path") val backdropPath: String?,
    @SerializedName("first_air_date") val firstAirDate: String?,
    @SerializedName("vote_average") val voteAverage: Double,
    @SerializedName("vote_count") val voteCount: Int,
    @SerializedName("genre_ids") val genreIds: List<Int>? = null
) {
    val fullPosterUrl: String?
        get() = posterPath?.let { "https://image.tmdb.org/t/p/w500$it" }

    val fullBackdropUrl: String?
        get() = backdropPath?.let { "https://image.tmdb.org/t/p/w1280$it" }
}

data class MovieDetailsDto(
    val id: Int,
    val title: String,
    val overview: String?,
    @SerializedName("poster_path") val posterPath: String?,
    @SerializedName("backdrop_path") val backdropPath: String?,
    @SerializedName("release_date") val releaseDate: String?,
    @SerializedName("vote_average") val voteAverage: Double,
    val runtime: Int?,
    val tagline: String?,
    @SerializedName("original_language") val originalLanguage: String? = null,
    val status: String? = null,
    val genres: List<GenreDto>? = null,
    @SerializedName("imdb_id") val imdbId: String? = null,
    @SerializedName("production_companies") val productionCompanies: List<ProductionCompanyDto>? = null,
    val credits: CreditsDto? = null,
    val similar: TmdbPageResponse<MovieDto>? = null,
    val recommendations: TmdbPageResponse<MovieDto>? = null,
    @SerializedName("release_dates") val releaseDates: ReleaseDatesResponseDto? = null,
    val images: TmdbImagesDto? = null
) {
    val fullPosterUrl: String?
        get() = posterPath?.let {
            if (it.startsWith("http://") || it.startsWith("https://")) it
            else "https://image.tmdb.org/t/p/w780$it"
        }

    val fullBackdropUrl: String?
        get() = backdropPath?.let {
            if (it.startsWith("http://") || it.startsWith("https://")) it
            else "https://image.tmdb.org/t/p/w1280$it"
        }

    val fullLogoUrl: String?
        get() = selectBestLogoUrl(images?.logos)

    val certification: String
        get() {
            val results = releaseDates?.results.orEmpty()
            val usCert = results.firstOrNull { it.iso31661 == "US" }
                ?.releaseDates?.firstOrNull { !it.certification.isNullOrBlank() }?.certification
            if (!usCert.isNullOrBlank()) return usCert
            val anyCert = results.asSequence()
                .flatMap { it.releaseDates.orEmpty().asSequence() }
                .mapNotNull { it.certification?.takeIf { c -> c.isNotBlank() } }
                .firstOrNull()
            return anyCert ?: "R"
        }

    val isEarlyProduction: Boolean
        get() = TmdbReleaseHelper.isEarlyProductionStatus(status)

    val formattedReleaseDate: String?
        get() = TmdbReleaseHelper.formatDisplayDate(releaseDate)

    fun isUnreleased(todayIso: String = TmdbReleaseHelper.currentIsoDate()): Boolean =
        TmdbReleaseHelper.isTitleUnreleased(status, releaseDate, todayIso)
}

data class TmdbImagesDto(
    val logos: List<TmdbImageItemDto>? = null,
    val backdrops: List<TmdbImageItemDto>? = null,
    val posters: List<TmdbImageItemDto>? = null
)

data class TmdbImageItemDto(
    @SerializedName("file_path") val filePath: String?,
    @SerializedName("iso_639_1") val iso6391: String?,
    @SerializedName("aspect_ratio") val aspectRatio: Double? = null,
    @SerializedName("vote_average") val voteAverage: Double? = null,
    @SerializedName("vote_count") val voteCount: Int? = null,
    val width: Int? = null,
    val height: Int? = null
)

internal fun selectBestLogoUrl(logos: List<TmdbImageItemDto>?): String? {
    if (logos.isNullOrEmpty()) return null
    val validLogos = logos.filter {
        !it.filePath.isNullOrBlank() && !it.filePath.endsWith(".svg", ignoreCase = true)
    }
    val pool = validLogos.ifEmpty { logos.filter { !it.filePath.isNullOrBlank() } }
    if (pool.isEmpty()) return null

    val best = pool.sortedWith(
        compareBy<TmdbImageItemDto> { item ->
            when (item.iso6391) {
                "en" -> 0
                null, "" -> 1
                "hi" -> 2
                else -> 3
            }
        }.thenByDescending { item ->
            val ar = item.aspectRatio ?: 2.5
            if (ar in 1.2..6.5) 1 else 0
        }.thenByDescending { item ->
            item.voteAverage ?: 0.0
        }.thenByDescending { item ->
            item.voteCount ?: 0
        }
    ).firstOrNull()

    return best?.filePath?.let { "https://image.tmdb.org/t/p/w500$it" }
}

data class GenreDto(
    val id: Int,
    val name: String
)

data class ProductionCompanyDto(
    val id: Int,
    val name: String
)

data class CreatorDto(
    val id: Int,
    val name: String,
    @SerializedName("profile_path") val profilePath: String?
)

data class CreditsDto(
    val cast: List<CastMemberDto>? = null,
    val crew: List<CrewMemberDto>? = null
)

data class CastMemberDto(
    val id: Int,
    val name: String,
    val character: String?,
    @SerializedName("profile_path") val profilePath: String?,
    val order: Int? = null,
    @SerializedName("known_for_department") val knownForDepartment: String? = null
) {
    val fullProfileUrl: String?
        get() = profilePath?.let { "https://image.tmdb.org/t/p/w342$it" }
}

data class CrewMemberDto(
    val id: Int,
    val name: String,
    val job: String?,
    val department: String?,
    @SerializedName("profile_path") val profilePath: String? = null
) {
    val fullProfileUrl: String?
        get() = profilePath?.let { "https://image.tmdb.org/t/p/w342$it" }
}

data class ReleaseDatesResponseDto(
    val results: List<ReleaseDatesResultDto>? = null
)

data class ReleaseDatesResultDto(
    @SerializedName("iso_3166_1") val iso31661: String?,
    @SerializedName("release_dates") val releaseDates: List<ReleaseDateItemDto>?
)

data class ReleaseDateItemDto(
    val certification: String?
)

data class ContentRatingsResponseDto(
    val results: List<ContentRatingItemDto>? = null
)

data class ContentRatingItemDto(
    @SerializedName("iso_3166_1") val iso31661: String?,
    val rating: String?
)

data class TmdbExternalIdsDto(
    val id: Int,
    @SerializedName("imdb_id") val imdbId: String?
)

data class TvDetailsDto(
    val id: Int,
    val name: String,
    val overview: String?,
    @SerializedName("poster_path") val posterPath: String?,
    @SerializedName("backdrop_path") val backdropPath: String?,
    @SerializedName("first_air_date") val firstAirDate: String?,
    @SerializedName("vote_average") val voteAverage: Double,
    val tagline: String? = null,
    @SerializedName("original_language") val originalLanguage: String? = null,
    val status: String? = null,
    val genres: List<GenreDto>? = null,
    @SerializedName("imdb_id") val imdbId: String? = null,
    @SerializedName("episode_run_time") val episodeRunTime: List<Int>? = null,
    @SerializedName("number_of_seasons") val numberOfSeasons: Int? = null,
    @SerializedName("number_of_episodes") val numberOfEpisodes: Int? = null,
    @SerializedName("created_by") val createdBy: List<CreatorDto>? = null,
    @SerializedName("production_companies") val productionCompanies: List<ProductionCompanyDto>? = null,
    val seasons: List<TvSeasonSummaryDto>? = null,
    val credits: CreditsDto? = null,
    val similar: TmdbPageResponse<TvDto>? = null,
    val recommendations: TmdbPageResponse<TvDto>? = null,
    @SerializedName("content_ratings") val contentRatings: ContentRatingsResponseDto? = null,
    val images: TmdbImagesDto? = null
) {
    val fullPosterUrl: String?
        get() = posterPath?.let {
            if (it.startsWith("http://") || it.startsWith("https://")) it
            else "https://image.tmdb.org/t/p/w780$it"
        }

    val fullBackdropUrl: String?
        get() = backdropPath?.let {
            if (it.startsWith("http://") || it.startsWith("https://")) it
            else "https://image.tmdb.org/t/p/w1280$it"
        }

    val fullLogoUrl: String?
        get() = selectBestLogoUrl(images?.logos)

    val certification: String
        get() {
            val results = contentRatings?.results.orEmpty()
            val usRating = results.firstOrNull { it.iso31661 == "US" }?.rating
            if (!usRating.isNullOrBlank()) return usRating
            return results.firstOrNull { !it.rating.isNullOrBlank() }?.rating ?: "TV-MA"
        }

    val isEarlyProduction: Boolean
        get() = TmdbReleaseHelper.isEarlyProductionStatus(status)

    val formattedReleaseDate: String?
        get() = TmdbReleaseHelper.formatDisplayDate(firstAirDate)

    fun isUnreleased(todayIso: String = TmdbReleaseHelper.currentIsoDate()): Boolean =
        TmdbReleaseHelper.isTitleUnreleased(status, firstAirDate, todayIso)
}

data class TvSeasonSummaryDto(
    val id: Int,
    @SerializedName("season_number") val seasonNumber: Int,
    val name: String,
    @SerializedName("episode_count") val episodeCount: Int? = null,
    @SerializedName("poster_path") val posterPath: String? = null,
    @SerializedName("air_date") val airDate: String? = null
)

data class TvSeasonDetailsDto(
    val id: Int,
    @SerializedName("season_number") val seasonNumber: Int,
    val name: String?,
    val overview: String?,
    val episodes: List<TvEpisodeDto>?
)

data class TvEpisodeDto(
    val id: Int,
    @SerializedName("episode_number") val episodeNumber: Int,
    @SerializedName("season_number") val seasonNumber: Int,
    val name: String,
    val overview: String?,
    @SerializedName("still_path") val stillPath: String?,
    @SerializedName("air_date") val airDate: String?,
    val runtime: Int?,
    @SerializedName("vote_average") val voteAverage: Double? = null,
    val crew: List<CrewMemberDto>? = null
) {
    val fullStillUrl: String?
        get() = stillPath?.let { "https://image.tmdb.org/t/p/w500$it" }

    val formattedAirDate: String?
        get() = TmdbReleaseHelper.formatDisplayDate(airDate)

    fun isUnaired(todayIso: String = TmdbReleaseHelper.currentIsoDate()): Boolean =
        TmdbReleaseHelper.isFutureDate(airDate, todayIso)
}

/**
 * Unified shelf item wrapping either a Movie or a TV Series for mixed Home feeds & Category grids.
 */
data class HomeMediaItem(
    val id: Int,
    val title: String,
    val overview: String?,
    val posterPath: String?,
    val backdropPath: String?,
    val releaseDate: String?,
    val voteAverage: Double,
    val voteCount: Int = 0,
    val isTv: Boolean = false
) {
    val fullPosterUrl: String?
        get() = posterPath?.let { "https://image.tmdb.org/t/p/w500$it" }

    val fullBackdropUrl: String?
        get() = backdropPath?.let { "https://image.tmdb.org/t/p/w1280$it" }

    /** Composite key distinguishing Movie vs TV IDs when numeric TMDB IDs overlap. */
    val uniqueKey: String
        get() = "${if (isTv) "tv" else "mv"}_$id"
}

/**
 * Unified Hero Carousel item wrapping either a MovieDetailsDto or a TvDetailsDto.
 */
data class HeroBannerItem(
    val id: Int,
    val title: String,
    val overview: String?,
    val posterPath: String?,
    val backdropPath: String?,
    val logoUrl: String?,
    val releaseDate: String?,
    val voteAverage: Double,
    val runtimeMinutes: Int? = null,
    val seasonsCount: Int? = null,
    val status: String? = null,
    val genres: List<GenreDto>? = null,
    val isTv: Boolean = false
) {
    val fullPosterUrl: String?
        get() = posterPath?.let {
            if (it.startsWith("http://") || it.startsWith("https://")) it
            else "https://image.tmdb.org/t/p/w780$it"
        }

    val fullBackdropUrl: String?
        get() = backdropPath?.let {
            if (it.startsWith("http://") || it.startsWith("https://")) it
            else "https://image.tmdb.org/t/p/w1280$it"
        }

    val uniqueKey: String
        get() = "${if (isTv) "tv" else "mv"}_$id"

    val formattedReleaseDate: String?
        get() = TmdbReleaseHelper.formatDisplayDate(releaseDate)

    fun isUnreleased(todayIso: String = TmdbReleaseHelper.currentIsoDate()): Boolean =
        TmdbReleaseHelper.isTitleUnreleased(status, releaseDate, todayIso)
}

fun MovieDto.toHomeMediaItem(): HomeMediaItem = HomeMediaItem(
    id = id,
    title = title,
    overview = overview,
    posterPath = posterPath,
    backdropPath = backdropPath,
    releaseDate = releaseDate,
    voteAverage = voteAverage,
    voteCount = voteCount,
    isTv = false
)

fun TvDto.toHomeMediaItem(): HomeMediaItem = HomeMediaItem(
    id = id,
    title = name,
    overview = overview,
    posterPath = posterPath,
    backdropPath = backdropPath,
    releaseDate = firstAirDate,
    voteAverage = voteAverage,
    voteCount = voteCount,
    isTv = true
)

fun MovieDetailsDto.toHeroBannerItem(): HeroBannerItem = HeroBannerItem(
    id = id,
    title = title,
    overview = overview,
    posterPath = posterPath,
    backdropPath = backdropPath,
    logoUrl = fullLogoUrl,
    releaseDate = releaseDate,
    voteAverage = voteAverage,
    runtimeMinutes = runtime,
    seasonsCount = null,
    status = status,
    genres = genres,
    isTv = false
)

fun TvDetailsDto.toHeroBannerItem(): HeroBannerItem = HeroBannerItem(
    id = id,
    title = name,
    overview = overview,
    posterPath = posterPath,
    backdropPath = backdropPath,
    logoUrl = fullLogoUrl,
    releaseDate = firstAirDate,
    voteAverage = voteAverage,
    runtimeMinutes = episodeRunTime?.firstOrNull(),
    seasonsCount = numberOfSeasons,
    status = status,
    genres = genres,
    isTv = true
)
