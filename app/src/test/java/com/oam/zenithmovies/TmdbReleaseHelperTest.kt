package com.oam.zenithmovies

import com.oam.zenithmovies.data.api.MovieDetailsDto
import com.oam.zenithmovies.data.api.TmdbImageItemDto
import com.oam.zenithmovies.data.api.TmdbImagesDto
import com.oam.zenithmovies.data.api.TmdbReleaseHelper
import com.oam.zenithmovies.data.api.TvDetailsDto
import com.oam.zenithmovies.data.api.TvEpisodeDto
import com.oam.zenithmovies.data.api.selectDetailsPosterUrls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TmdbReleaseHelperTest {

    private val fixedToday = "2026-12-05"

    @Test
    fun upcomingMovieStatusAndFutureDateDetectedAsUnreleased() {
        val doomsdayInProduction = MovieDetailsDto(
            id = 1003596,
            title = "Avengers: Doomsday",
            overview = null,
            posterPath = null,
            backdropPath = null,
            releaseDate = "2026-12-18",
            voteAverage = 0.0,
            runtime = null,
            tagline = null,
            status = "Post Production"
        )

        assertFalse(doomsdayInProduction.isEarlyProduction)
        assertTrue(doomsdayInProduction.isUnreleased(fixedToday))
        assertEquals("Dec 18, 2026", doomsdayInProduction.formattedReleaseDate)
    }

    @Test
    fun earlyProductionMovieDetectedEvenWithoutDate() {
        val plannedMovie = MovieDetailsDto(
            id = 123,
            title = "Secret Wars",
            overview = null,
            posterPath = null,
            backdropPath = null,
            releaseDate = null,
            voteAverage = 0.0,
            runtime = null,
            tagline = null,
            status = "In Production"
        )

        assertTrue(plannedMovie.isEarlyProduction)
        assertTrue(plannedMovie.isUnreleased(fixedToday))
        assertNull(plannedMovie.formattedReleaseDate)
    }

    @Test
    fun releasedMovieWithPastDateIsPlayable() {
        val releasedMovie = MovieDetailsDto(
            id = 550,
            title = "Fight Club",
            overview = null,
            posterPath = null,
            backdropPath = null,
            releaseDate = "1999-10-15",
            voteAverage = 8.4,
            runtime = 139,
            tagline = null,
            status = "Released"
        )

        assertFalse(releasedMovie.isEarlyProduction)
        assertFalse(releasedMovie.isUnreleased(fixedToday))
        assertEquals("Oct 15, 1999", releasedMovie.formattedReleaseDate)
    }

    @Test
    fun releasedStatusWithFutureDateIsStillTreatedAsUnreleased() {
        val futureMarkedReleased = MovieDetailsDto(
            id = 999,
            title = "Premature Flag Film",
            overview = null,
            posterPath = null,
            backdropPath = null,
            releaseDate = "2027-05-01",
            voteAverage = 0.0,
            runtime = null,
            tagline = null,
            status = "Released"
        )

        assertFalse(futureMarkedReleased.isEarlyProduction)
        assertTrue(futureMarkedReleased.isUnreleased(fixedToday))
        assertEquals("May 1, 2027", futureMarkedReleased.formattedReleaseDate)
    }

    @Test
    fun tvShowAndIndividualEpisodeUnairedDetection() {
        val ongoingShow = TvDetailsDto(
            id = 1399,
            name = "Ongoing Series",
            overview = null,
            posterPath = null,
            backdropPath = null,
            firstAirDate = "2022-01-01",
            voteAverage = 8.5,
            status = "Returning Series"
        )
        val airedEpisode = TvEpisodeDto(
            id = 1,
            episodeNumber = 1,
            seasonNumber = 2,
            name = "Aired Episode",
            overview = null,
            stillPath = null,
            airDate = "2026-11-20",
            runtime = 45
        )
        val upcomingEpisode = TvEpisodeDto(
            id = 2,
            episodeNumber = 2,
            seasonNumber = 2,
            name = "Upcoming Finale",
            overview = null,
            stillPath = null,
            airDate = "2026-12-25",
            runtime = null
        )

        assertFalse(ongoingShow.isUnreleased(fixedToday))
        assertFalse(airedEpisode.isUnaired(fixedToday))
        assertTrue(upcomingEpisode.isUnaired(fixedToday))
        assertEquals("Dec 25, 2026", upcomingEpisode.formattedAirDate)
    }

    @Test
    fun yearOnlyAndInvalidDateEdgeCasesHandledSafely() {
        assertTrue(TmdbReleaseHelper.isFutureDate("2027", fixedToday))
        assertFalse(TmdbReleaseHelper.isFutureDate("2024", fixedToday))
        assertEquals("2027", TmdbReleaseHelper.formatDisplayDate("2027"))
        assertFalse(TmdbReleaseHelper.isFutureDate("2026-12-05", fixedToday))
        assertFalse(TmdbReleaseHelper.isFutureDate("invalid-date", fixedToday))
    }

    @Test
    fun galleryPosterUrlsDeduplicatesRanksAndStaysSingleWhenNoExtraPostersExist() {
        val movieWithMultiple = MovieDetailsDto(
            id = 27205,
            title = "Inception",
            overview = null,
            posterPath = "/primary.jpg",
            backdropPath = "/backdrop.jpg",
            releaseDate = "2010-07-15",
            voteAverage = 8.4,
            runtime = 148,
            tagline = null,
            originalLanguage = "en",
            images = TmdbImagesDto(
                posters = listOf(
                    // Duplicate of primary poster should be skipped
                    TmdbImageItemDto("/primary.jpg", iso6391 = "en", aspectRatio = 0.667, voteAverage = 9.0, voteCount = 200),
                    // SVG or landscape ratio should be ignored
                    TmdbImageItemDto("/vector.svg", iso6391 = "en", aspectRatio = 0.667, voteAverage = 8.0, voteCount = 50),
                    TmdbImageItemDto("/wide.jpg", iso6391 = "en", aspectRatio = 1.778, voteAverage = 9.0, voteCount = 50),
                    // Lower-ranked foreign vs higher-ranked English/textless
                    TmdbImageItemDto("/alt_fr.jpg", iso6391 = "fr", aspectRatio = 0.667, voteAverage = 8.5, voteCount = 100),
                    TmdbImageItemDto("/alt_textless.jpg", iso6391 = null, aspectRatio = 0.667, voteAverage = 7.5, voteCount = 40),
                    TmdbImageItemDto("/alt_en.jpg", iso6391 = "en", aspectRatio = 0.667, voteAverage = 8.2, voteCount = 90)
                ),
                backdrops = listOf(
                    TmdbImageItemDto("/bd2.jpg", iso6391 = null, aspectRatio = 1.778, voteAverage = 8.0, voteCount = 10)
                )
            )
        )

        val movieGallery = movieWithMultiple.galleryPosterUrls
        assertEquals(
            listOf(
                "https://image.tmdb.org/t/p/w780/primary.jpg",
                "https://image.tmdb.org/t/p/w780/alt_en.jpg",
                "https://image.tmdb.org/t/p/w780/alt_textless.jpg",
                "https://image.tmdb.org/t/p/w780/alt_fr.jpg"
            ),
            movieGallery
        )

        // Single poster without extras remains size == 1 (does NOT cycle into backdrops)
        val tvSinglePoster = TvDetailsDto(
            id = 103516,
            name = "Panchayat",
            overview = null,
            posterPath = "/only.jpg",
            backdropPath = "/bd.jpg",
            firstAirDate = "2020-04-03",
            voteAverage = 8.9,
            images = TmdbImagesDto(
                posters = listOf(
                    TmdbImageItemDto("/only.jpg", iso6391 = "hi", aspectRatio = 0.667)
                ),
                backdrops = listOf(
                    TmdbImageItemDto("/bd_extra.jpg", iso6391 = null, aspectRatio = 1.778)
                )
            )
        )
        assertEquals(listOf("https://image.tmdb.org/t/p/w780/only.jpg"), tvSinglePoster.galleryPosterUrls)

        // Respects maxCount cap and full URL inputs
        val capped = selectDetailsPosterUrls(
            primaryPosterPath = "https://image.tmdb.org/t/p/w500/primary.jpg",
            fallbackBackdropPath = null,
            images = TmdbImagesDto(
                posters = listOf(
                    TmdbImageItemDto("/primary.jpg", iso6391 = "en", aspectRatio = 0.667),
                    TmdbImageItemDto("/p2.jpg", iso6391 = "en", aspectRatio = 0.667),
                    TmdbImageItemDto("/p3.jpg", iso6391 = "en", aspectRatio = 0.667)
                )
            ),
            maxCount = 2
        )
        assertEquals(
            listOf(
                "https://image.tmdb.org/t/p/w500/primary.jpg",
                "https://image.tmdb.org/t/p/w780/p2.jpg"
            ),
            capped
        )
    }
}
