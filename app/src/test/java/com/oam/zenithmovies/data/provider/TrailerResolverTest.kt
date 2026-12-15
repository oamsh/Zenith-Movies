package com.oam.zenithmovies.data.provider

import com.oam.zenithmovies.data.provider.vega.VegaPost
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrailerResolverTest {

    private fun stream(url: String, server: String = "YouTube HLS"): StreamItem = StreamItem(
        url = url,
        title = "Official Trailer",
        serverName = server,
        qualityBadge = "1080p",
        providerId = "youtube",
        providerName = "YouTube",
        mediaType = StreamMediaType.HLS
    )

    @Test
    fun `parseDurationSeconds parses standard timestamps and shorts labels`() {
        assertEquals(144, TrailerResolver.parseDurationSeconds("2:24"))
        assertEquals(3605, TrailerResolver.parseDurationSeconds("1:00:05"))
        assertEquals(15, TrailerResolver.parseDurationSeconds("SHORTS"))
        assertNull(TrailerResolver.parseDurationSeconds(null))
    }

    @Test
    fun `extractMentionedSeasons detects full and abbreviated season tokens`() {
        assertEquals(setOf(2), TrailerResolver.extractMentionedSeasons("Stranger Things Season 2 Official Trailer"))
        assertEquals(setOf(4), TrailerResolver.extractMentionedSeasons("The Boys S04 Official Trailer"))
        assertEquals(setOf(3), TrailerResolver.extractMentionedSeasons("Panchayat S3 | Prime Video"))
        assertTrue(TrailerResolver.extractMentionedSeasons("Inception Official Trailer").isEmpty())
    }

    @Test
    fun `youtube search ranking filters out shorts and short promos even when labeled trailer`() {
        val posts = listOf(
            VegaPost(
                title = "Clayface Official Trailer #shorts",
                link = "https://www.youtube.com/watch?v=shortTag111",
                imageUrl = "",
                providerId = "youtube",
                durationText = "0:24"
            ),
            VegaPost(
                title = "Clayface Official Trailer Short",
                link = "https://www.youtube.com/shorts/shortUrl222",
                imageUrl = "",
                providerId = "youtube",
                durationText = "SHORTS"
            ),
            VegaPost(
                title = "Clayface (2026) Official Trailer Teaser Promo",
                link = "https://www.youtube.com/watch?v=shortDur333",
                imageUrl = "",
                providerId = "youtube",
                durationText = "0:18"
            ),
            VegaPost(
                title = "Clayface | Official Trailer (2026) | DC Studios",
                link = "https://www.youtube.com/watch?v=fullTrailer4",
                imageUrl = "",
                providerId = "youtube",
                tag = "DC • 4.2M views",
                durationText = "2:28"
            )
        )

        val ranked = TrailerResolver.rankYouTubeSearchCandidates(
            posts = posts,
            title = "Clayface",
            releaseYear = "2026",
            isTv = false
        )

        assertEquals(listOf("https://www.youtube.com/watch?v=fullTrailer4"), ranked)
        assertFalse(ranked.any { it.contains("short") })
    }

    @Test
    fun `tv series season 2 picks season 2 trailer and rejects season 5 latest trailer`() {
        val posts = listOf(
            VegaPost(
                title = "Stranger Things Season 5 | Official Trailer (2025) | Netflix",
                link = "https://www.youtube.com/watch?v=stSeason5latest",
                imageUrl = "",
                providerId = "youtube",
                tag = "Netflix • 50M views",
                durationText = "2:45"
            ),
            VegaPost(
                title = "Stranger Things Season 4 Official Trailer | Netflix",
                link = "https://www.youtube.com/watch?v=stSeason4",
                imageUrl = "",
                providerId = "youtube",
                tag = "Netflix • 30M views",
                durationText = "3:01"
            ),
            VegaPost(
                title = "Stranger Things Season 2 | Official Trailer [HD] | Netflix",
                link = "https://www.youtube.com/watch?v=stSeason2exact",
                imageUrl = "",
                providerId = "youtube",
                tag = "Netflix • 22M views",
                durationText = "2:55"
            )
        )

        val ranked = TrailerResolver.rankYouTubeSearchCandidates(
            posts = posts,
            title = "Stranger Things",
            releaseYear = "2017",
            isTv = true,
            seasonNumber = 2
        )

        assertEquals(listOf("https://www.youtube.com/watch?v=stSeason2exact"), ranked)
    }

    @Test
    fun `tv series season 1 keeps unnumbered original trailer while rejecting season 3`() {
        val posts = listOf(
            VegaPost(
                title = "Mirzapur Season 3 Official Trailer | Prime Video",
                link = "https://www.youtube.com/watch?v=mirzapurS3",
                imageUrl = "",
                providerId = "youtube",
                tag = "Prime Video",
                durationText = "2:40"
            ),
            VegaPost(
                title = "Mirzapur - Official Trailer | Prime Video (2018)",
                link = "https://www.youtube.com/watch?v=mirzapurS1original",
                imageUrl = "",
                providerId = "youtube",
                tag = "Prime Video",
                durationText = "2:30"
            )
        )

        val ranked = TrailerResolver.rankYouTubeSearchCandidates(
            posts = posts,
            title = "Mirzapur",
            releaseYear = "2018",
            isTv = true,
            seasonNumber = 1
        )

        assertEquals(listOf("https://www.youtube.com/watch?v=mirzapurS1original"), ranked)
    }

    @Test
    fun `youtube search ranking promotes official studio trailers and demotes reactions and fan edits`() {
        val posts = listOf(
            VegaPost(
                title = "The Odyssey Trailer REACTION & Breakdown!",
                link = "https://www.youtube.com/watch?v=react111111",
                imageUrl = "",
                providerId = "youtube",
                durationText = "12:15"
            ),
            VegaPost(
                title = "The Odyssey (2026) Fan Made Concept Trailer",
                link = "https://www.youtube.com/watch?v=fan22222222",
                imageUrl = "",
                providerId = "youtube",
                durationText = "1:50"
            ),
            VegaPost(
                title = "The Odyssey | Official Trailer (2026) | Universal Pictures",
                link = "https://www.youtube.com/watch?v=off33333333",
                imageUrl = "",
                providerId = "youtube",
                tag = "Universal Pictures • 8M views",
                durationText = "2:35"
            ),
            VegaPost(
                title = "Unrelated Movie Promo 2026",
                link = "https://www.youtube.com/watch?v=other444444",
                imageUrl = "",
                providerId = "youtube",
                durationText = "1:10"
            )
        )

        val ranked = TrailerResolver.rankYouTubeSearchCandidates(
            posts = posts,
            title = "The Odyssey",
            releaseYear = "2026",
            isTv = false
        )
        assertEquals("https://www.youtube.com/watch?v=off33333333", ranked.first())
        assertEquals("https://www.youtube.com/watch?v=react111111", ranked.last())
    }

    @Test
    fun `resolveTrailerStreams queries selected season specifically and does not fall back to generic query for season 2+`() = runBlocking {
        val searchQueries = mutableListOf<String>()
        val targetWatchUrl = "https://www.youtube.com/watch?v=ytSeason2found"

        val res = TrailerResolver.resolveTrailerStreams(
            title = "Panchayat",
            releaseYear = "2022",
            isTv = true,
            seasonNumber = 2,
            searchPostsFn = { q ->
                searchQueries.add(q)
                if (q == "Panchayat Season 2 official trailer") {
                    listOf(
                        VegaPost(
                            title = "Panchayat Season 2 Official Trailer | Prime Video",
                            link = targetWatchUrl,
                            imageUrl = "",
                            providerId = "youtube",
                            tag = "Prime Video",
                            durationText = "2:22"
                        )
                    )
                } else {
                    emptyList()
                }
            },
            getStreamsFn = { url, _ ->
                if (url == targetWatchUrl) listOf(stream("https://cdn.example.com/panchayat_s2.m3u8"))
                else emptyList()
            }
        )

        assertNotNull(res)
        assertEquals(targetWatchUrl, res!!.watchUrl)
        assertEquals(
            listOf(
                "Panchayat Season 2 2022 official trailer",
                "Panchayat Season 2 official trailer"
            ),
            searchQueries
        )
        assertFalse(
            TrailerResolver.buildSearchQueries("Panchayat", "2022", isTv = true, seasonNumber = 2)
                .any { !it.contains("2") }
        )
    }

    @Test
    fun `resolveTrailerStreams returns null when YouTube returns no playable streams`() = runBlocking {
        val res = TrailerResolver.resolveTrailerStreams(
            title = "Unknown Film",
            releaseYear = "2026",
            isTv = false,
            searchPostsFn = { emptyList() },
            getStreamsFn = { _, _ -> emptyList() }
        )

        assertNull(res)
    }
}
