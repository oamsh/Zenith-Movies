package com.oam.zenithmovies

import com.oam.zenithmovies.data.api.MovieDetailsDto
import com.oam.zenithmovies.data.api.TmdbReleaseHelper
import com.oam.zenithmovies.data.api.TvDetailsDto
import com.oam.zenithmovies.data.api.TvEpisodeDto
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
}
