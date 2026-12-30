package com.oam.zenithmovies.ui.screens.player

import com.oam.zenithmovies.data.api.CastMemberDto
import com.oam.zenithmovies.data.api.CreatorDto
import com.oam.zenithmovies.data.api.CreditsDto
import com.oam.zenithmovies.data.api.CrewMemberDto
import com.oam.zenithmovies.data.api.GenreDto
import com.oam.zenithmovies.data.api.MovieDetailsDto
import com.oam.zenithmovies.data.api.ProductionCompanyDto
import com.oam.zenithmovies.data.api.ProductionCountryDto
import com.oam.zenithmovies.data.api.TvDetailsDto
import com.oam.zenithmovies.data.api.TvEpisodeDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class PlayerXRayUtilsTest {

    @Test
    fun computeRuntimeFinishSummary_returnsNullWhenDurationInvalid() {
        assertNull(computeRuntimeFinishSummary(positionMs = 0L, durationMs = 0L, playbackSpeed = 1.0f))
        assertNull(computeRuntimeFinishSummary(positionMs = 1000L, durationMs = -10L, playbackSpeed = 1.0f))
    }

    @Test
    fun computeRuntimeFinishSummary_accountsForPlaybackSpeed() {
        // 60 minutes remaining at 2.0x speed = 30 minutes wall clock
        val now = 1_700_000_000_000L
        val summary = computeRuntimeFinishSummary(
            positionMs = 60L * 60_000L,
            durationMs = 120L * 60_000L,
            playbackSpeed = 2.0f,
            nowEpochMs = now,
            locale = Locale.US
        )
        assertNotNull(summary)
        assertEquals(120, summary!!.totalMinutes)
        assertEquals("30m left", summary.remainingLabel)
        assertTrue(summary.finishClockLabel.startsWith("Ends at "))
    }

    @Test
    fun formatVoteCountCompact_formatsThousandsAndMillions() {
        assertEquals("420", formatVoteCountCompact(420))
        assertEquals("14.5K", formatVoteCountCompact(14_500))
        assertEquals("1.2M", formatVoteCountCompact(1_200_000))
    }

    @Test
    fun buildMovieXRayData_extractsDirectorsWritersStudiosAndSortedCast() {
        val movie = MovieDetailsDto(
            id = 27205,
            title = "Inception",
            overview = "A thief steals corporate secrets through dream-sharing technology.",
            posterPath = "/poster.jpg",
            backdropPath = "/backdrop.jpg",
            releaseDate = "2010-07-16",
            voteAverage = 8.37,
            runtime = 148,
            tagline = "Your mind is the scene of the crime.",
            originalLanguage = "en",
            productionCountries = listOf(ProductionCountryDto("US", "United States of America")),
            voteCount = 36_200,
            genres = listOf(GenreDto(28, "Action"), GenreDto(878, "Science Fiction")),
            productionCompanies = listOf(ProductionCompanyDto(923, "Legendary Pictures")),
            credits = CreditsDto(
                cast = listOf(
                    CastMemberDto(2, "Joseph Gordon-Levitt", "Arthur", "/jgl.jpg", order = 1),
                    CastMemberDto(1, "Leonardo DiCaprio", "Dom Cobb", "/leo.jpg", order = 0)
                ),
                crew = listOf(
                    CrewMemberDto(525, "Christopher Nolan", "Director", "Directing", "/nolan.jpg"),
                    CrewMemberDto(525, "Christopher Nolan", "Writer", "Writing", "/nolan.jpg")
                )
            )
        )

        val xray = buildMovieXRayData(movie)
        assertEquals("Inception", xray.title)
        assertEquals("2010", xray.year)
        assertEquals(148, xray.tmdbRuntimeMinutes)
        assertEquals(listOf("Christopher Nolan"), xray.directors.map { it.name })
        assertEquals(listOf("Christopher Nolan"), xray.writers)
        assertEquals(listOf("Legendary Pictures"), xray.studios)
        assertEquals(listOf("Leonardo DiCaprio", "Joseph Gordon-Levitt"), xray.cast.map { it.name })
        assertEquals("Dom Cobb", xray.cast.first().character)
    }

    @Test
    fun buildTvXRayData_prefersEpisodeMetadataAndIncludesCreators() {
        val tv = TvDetailsDto(
            id = 1396,
            name = "Breaking Bad",
            overview = "A chemistry teacher diagnosed with cancer turns to manufacturing meth.",
            posterPath = "/bb.jpg",
            backdropPath = "/bb_bg.jpg",
            firstAirDate = "2008-01-20",
            voteAverage = 8.9,
            episodeRunTime = listOf(47),
            numberOfSeasons = 5,
            numberOfEpisodes = 62,
            createdBy = listOf(CreatorDto(66633, "Vince Gilligan", "/vince.jpg")),
            credits = CreditsDto(
                cast = listOf(CastMemberDto(17419, "Bryan Cranston", "Walter White", "/bryan.jpg", order = 0))
            )
        )
        val ep = TvEpisodeDto(
            id = 62085,
            name = "Pilot",
            overview = "Walter White learns he has terminal lung cancer.",
            stillPath = null,
            episodeNumber = 1,
            seasonNumber = 1,
            airDate = null,
            runtime = 58
        )

        val xray = buildTvXRayData(tv, season = 1, episode = 1, episodeDto = ep, episodeTitleFallback = null)
        assertTrue(xray.isTv)
        assertEquals("S1:E1", xray.episodeLabel)
        assertEquals("Pilot", xray.episodeTitle)
        assertEquals("Walter White learns he has terminal lung cancer.", xray.episodeOverview)
        assertEquals(58, xray.tmdbRuntimeMinutes)
        assertEquals("5 Seasons • 62 Episodes", xray.seasonEpisodeSummary)
        assertEquals(listOf("Vince Gilligan"), xray.directors.map { it.name })
        assertEquals("Bryan Cranston", xray.cast.single().name)
    }
}
