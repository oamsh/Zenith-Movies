package com.oam.zenithmovies.streaming.player

import com.oam.zenithmovies.data.api.TvEpisodeDto
import com.oam.zenithmovies.data.api.TvSeasonSummaryDto
import com.oam.zenithmovies.data.provider.vega.VegaEpisode
import com.oam.zenithmovies.data.provider.vega.VegaLinkGroup
import com.oam.zenithmovies.data.provider.vega.VegaMetaInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderEpisodeMapperTest {

    @Test
    fun `extractSeasonNumber and extractEpisodeNumber handle OTT mirror and sandbox links`() {
        assertEquals(1, ProviderEpisodeMapper.extractSeasonNumber("Season 1", 0))
        assertEquals(2, ProviderEpisodeMapper.extractSeasonNumber("Season 02 (Hindi)", 0))
        assertEquals(3, ProviderEpisodeMapper.extractSeasonNumber("Vol 3", 1))
        assertEquals(4, ProviderEpisodeMapper.extractSeasonNumber("Extra Episodes", 3))

        val ottEp = VegaEpisode(
            id = "80054",
            title = "Episode 5: Sarama",
            link = "80054|nf|Sacred+Games|1|5"
        )
        assertEquals(5, ProviderEpisodeMapper.extractEpisodeNumber(ottEp, 1))
        assertEquals("Sarama", ProviderEpisodeMapper.cleanEpisodeDisplayTitle(ottEp.title, 5))

        val titleOnlyEp = VegaEpisode(
            id = "abc",
            title = "Episode 7: Rudra",
            link = "https://example.com/ep7"
        )
        assertEquals(7, ProviderEpisodeMapper.extractEpisodeNumber(titleOnlyEp, 2))
    }

    @Test
    fun `mergeProviderAndTmdbEpisodes preserves all 8 OTT episodes and enriches with TMDB stills`() {
        val providerEps = (1..8).map { ep ->
            VegaEpisode(
                id = "ep_$ep",
                title = "Episode $ep: Chapter $ep",
                link = "id_$ep|nf|Sacred+Games|1|$ep",
                description = "Provider synopsis $ep"
            )
        }
        val tmdbEps = listOf(
            TvEpisodeDto(
                id = 5001,
                episodeNumber = 1,
                seasonNumber = 1,
                name = "Ashwatthama",
                overview = "TMDB overview 1",
                stillPath = "/still1.jpg",
                airDate = "2018-07-06",
                runtime = 49
            ),
            TvEpisodeDto(
                id = 5002,
                episodeNumber = 2,
                seasonNumber = 1,
                name = "Halahala",
                overview = "TMDB overview 2",
                stillPath = "/still2.jpg",
                airDate = "2018-07-06",
                runtime = 43
            )
        )

        val merged = ProviderEpisodeMapper.mergeProviderAndTmdbEpisodes(
            seasonNum = 1,
            providerEpisodes = providerEps,
            tmdbEpisodes = tmdbEps
        )

        assertEquals(8, merged.size)
        assertEquals("Ashwatthama", merged[0].name)
        assertEquals("https://image.tmdb.org/t/p/w500/still1.jpg", merged[0].fullStillUrl)
        assertEquals(49, merged[0].runtime)
        assertEquals("Chapter 8", merged[7].name)
        assertEquals("Provider synopsis 8", merged[7].overview)
        // Ensure unique LazyColumn keys across all episodes
        assertEquals(8, merged.map { it.id }.distinct().size)
    }

    @Test
    fun `buildTvSeasons and findEpisodeForTarget resolve multi-season OTT link accurately`() {
        val meta = VegaMetaInfo(
            providerId = "netflixMirror",
            link = "701|nf|Sacred+Games",
            title = "Sacred Games",
            posterUrl = "",
            backdropUrl = "",
            logoUrl = "",
            synopsis = "",
            imdbId = "",
            tmdbId = 79744,
            type = "series",
            tags = listOf("2018"),
            cast = emptyList(),
            rating = "",
            linkList = listOf(
                VegaLinkGroup(title = "Season 1", episodesLink = "s1|701|nf|Sacred+Games|1"),
                VegaLinkGroup(title = "Season 2", episodesLink = "s2|701|nf|Sacred+Games|2")
            )
        )

        val groups = ProviderEpisodeMapper.buildSeasonGroups(meta)
        assertEquals(setOf(1, 2), groups.keys)

        val s1Eps = (1..8).map { VegaEpisode(title = "Episode $it", link = "s1_e$it|nf|Sacred|1|$it") }
        val s2Eps = (1..8).map { VegaEpisode(title = "Episode $it", link = "s2_e$it|nf|Sacred|2|$it") }
        val seasons = ProviderEpisodeMapper.buildTvSeasons(
            seasonGroups = groups,
            episodesBySeason = mapOf(1 to s1Eps),
            tmdbSeasons = listOf(TvSeasonSummaryDto(id = 2, seasonNumber = 2, name = "Season 2", episodeCount = 8)),
            fallbackSeason = 1,
            fallbackTotalEpisodes = 8
        )

        assertEquals(2, seasons.size)
        assertEquals(8, seasons[0].episodeCount)
        assertEquals(8, seasons[1].episodeCount)

        val targetEp = ProviderEpisodeMapper.findEpisodeForTarget(s2Eps, targetEpisodeNumber = 4)
        assertNotNull(targetEp)
        assertTrue(targetEp!!.link.startsWith("s2_e4|"))
    }
}
