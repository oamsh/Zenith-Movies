package com.oam.zenithmovies.data.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TmdbGenreAndArtistSearchTest {

    @Test
    fun genreCatalog_matchesExactAliasAndPrefixQueries() {
        assertTrue(TmdbGenreCatalog.matchGenres("a").isEmpty())

        val actionMatches = TmdbGenreCatalog.matchGenres("Action")
        assertEquals("Action", actionMatches.firstOrNull()?.displayName)

        val sciFiMatches = TmdbGenreCatalog.matchGenres("sci-fi")
        assertEquals("Science Fiction", sciFiMatches.firstOrNull()?.displayName)

        val animeMatches = TmdbGenreCatalog.matchGenres("anime")
        assertEquals("Animation", animeMatches.firstOrNull()?.displayName)

        val thrillerMatches = TmdbGenreCatalog.matchGenres("suspense")
        assertEquals("Thriller", thrillerMatches.firstOrNull()?.displayName)

        val romComMatches = TmdbGenreCatalog.matchGenres("romcom").map { it.displayName }
        assertTrue(romComMatches.contains("Comedy"))
        assertTrue(romComMatches.contains("Romance"))
    }

    @Test
    fun personCreditAndSearchDto_mapFilmographyAndSummariesCleanly() {
        val artist = PersonSearchDto(
            id = 500,
            name = "Tom Cruise",
            profilePath = "/eOh4ubpOm2I2g0V1160.jpg",
            knownForDepartment = "Acting",
            popularity = 98.5,
            knownFor = listOf(
                PersonKnownForDto(id = 361743, title = "Top Gun: Maverick", mediaType = "movie"),
                PersonKnownForDto(id = 575264, title = "Mission: Impossible", mediaType = "movie")
            )
        )
        assertEquals("https://image.tmdb.org/t/p/w342/eOh4ubpOm2I2g0V1160.jpg", artist.fullProfileUrl)
        assertEquals("Acting • Top Gun: Maverick, Mission: Impossible", artist.knownForSummary)

        val movieCredit = PersonCreditItemDto(
            id = 361743,
            title = "Top Gun: Maverick",
            mediaType = "movie",
            posterPath = "/62HCnUTziyWcpDaBO2i1DX17ljH.jpg",
            releaseDate = "2022-05-24",
            voteAverage = 8.2,
            voteCount = 9000
        ).toHomeMediaItem()
        assertNotNull(movieCredit)
        assertEquals("Top Gun: Maverick", movieCredit?.title)
        assertEquals(false, movieCredit?.isTv)

        val tvCredit = PersonCreditItemDto(
            id = 1396,
            name = "Breaking Bad",
            mediaType = "tv",
            posterPath = "/ggFHVNu6YYI5L9pCfOacjizRGt.jpg",
            firstAirDate = "2008-01-20",
            voteAverage = 8.9,
            voteCount = 14000
        ).toHomeMediaItem()
        assertNotNull(tvCredit)
        assertEquals("Breaking Bad", tvCredit?.title)
        assertEquals(true, tvCredit?.isTv)

        val missingPoster = PersonCreditItemDto(
            id = 123,
            title = "Unreleased",
            mediaType = "movie",
            posterPath = null
        ).toHomeMediaItem()
        assertNull(missingPoster)
    }
}
