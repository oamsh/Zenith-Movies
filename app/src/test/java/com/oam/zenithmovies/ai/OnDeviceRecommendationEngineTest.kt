package com.oam.zenithmovies.ai

import com.oam.zenithmovies.data.api.HomeMediaItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnDeviceRecommendationEngineTest {

    private fun sampleItem(
        id: Int,
        title: String,
        genres: List<Int>,
        isTv: Boolean = false,
        voteAverage: Double = 7.6,
        voteCount: Int = 1200,
        overview: String = ""
    ) = HomeMediaItem(
        id = id,
        title = title,
        overview = overview,
        posterPath = "/poster_$id.jpg",
        backdropPath = "/backdrop_$id.jpg",
        releaseDate = "2024-05-10",
        voteAverage = voteAverage,
        voteCount = voteCount,
        isTv = isTv,
        genreIds = genres
    )

    @Test
    fun `canonicalGenreIds unifies TV action and sci-fi genres with movie genres`() {
        val canonical = OnDeviceRecommendationScorer.canonicalGenreIds(listOf(10759, 10765))
        assertTrue(canonical.contains(28))
        assertTrue(canonical.contains(12))
        assertTrue(canonical.contains(878))
        assertTrue(canonical.contains(14))
    }

    @Test
    fun `rankRecommendations prioritizes genres matching user watch history and excludes active watch`() {
        val now = 1_750_000_000_000L
        val signals = listOf(
            UserAffinitySignal(
                uniqueKey = "mv_1",
                tmdbId = 1,
                title = "Interstellar",
                isTv = false,
                genreIds = listOf(878, 9648),
                overviewKeywords = listOf("space", "wormhole", "astronaut"),
                weight = 1.6,
                timestampMs = now - 3_600_000L
            )
        )
        val candidates = listOf(
            sampleItem(1, "Interstellar", listOf(878, 9648), voteAverage = 8.7),
            sampleItem(2, "Cosmic Odyssey", listOf(878, 9648), voteAverage = 7.9, overview = "astronaut wormhole space"),
            sampleItem(3, "Silly Slapstick", listOf(35), voteAverage = 7.1, overview = "wedding party laughs")
        )

        val ranked = OnDeviceRecommendationScorer.rankRecommendations(
            candidates = candidates,
            signals = signals,
            excludeUniqueKeys = setOf("mv_1"),
            selectedMood = MoodVibe.AUTO,
            timeWindow = TimeMoodWindow.EVENING,
            nowMs = now
        )

        assertFalse(ranked.any { it.item.id == 1 })
        assertEquals(2, ranked.first().item.id)
        assertTrue(ranked.first().reason.contains("Sci-Fi") || ranked.first().reason.contains("Mystery"))
    }

    @Test
    fun `explicit mood filter prioritizes matching mood genre over unrelated titles`() {
        val candidates = listOf(
            sampleItem(10, "Blood Alley", listOf(27, 53), voteAverage = 8.2),
            sampleItem(11, "Cozy Laughs", listOf(35, 10751), voteAverage = 7.2)
        )

        val chillPicks = OnDeviceRecommendationScorer.rankRecommendations(
            candidates = candidates,
            signals = emptyList(),
            selectedMood = MoodVibe.CHILL,
            timeWindow = TimeMoodWindow.LATE_NIGHT
        )

        assertEquals(11, chillPicks.first().item.id)
        assertEquals(MoodVibe.CHILL.badgeTitle, chillPicks.first().reason)
    }

    @Test
    fun `resolveTimeMoodWindow detects late night and weekend contexts`() {
        assertEquals(TimeMoodWindow.LATE_NIGHT, OnDeviceRecommendationScorer.resolveTimeMoodWindow(hourOfDay = 23, isWeekend = false))
        assertEquals(TimeMoodWindow.LATE_NIGHT, OnDeviceRecommendationScorer.resolveTimeMoodWindow(hourOfDay = 1, isWeekend = true))
        assertEquals(TimeMoodWindow.WEEKEND, OnDeviceRecommendationScorer.resolveTimeMoodWindow(hourOfDay = 15, isWeekend = true))
        assertEquals(TimeMoodWindow.EVENING, OnDeviceRecommendationScorer.resolveTimeMoodWindow(hourOfDay = 20, isWeekend = false))
    }

    @Test
    fun `legacy Gson deserialized HomeMediaItem without genreIds does not throw NPE`() {
        val gson = com.google.gson.Gson()
        val legacyJson = """
            {
              "id": 999,
              "title": "Legacy Cached Movie",
              "overview": "Cached from an older Zenith version without genreIds field.",
              "posterPath": "/legacy.jpg",
              "backdropPath": "/legacy_bg.jpg",
              "releaseDate": "2023-07-12",
              "voteAverage": 8.1,
              "voteCount": 500,
              "isTv": false
            }
        """.trimIndent()
        val legacyItem = gson.fromJson(legacyJson, HomeMediaItem::class.java)
        val ranked = OnDeviceRecommendationScorer.rankRecommendations(
            candidates = listOf(legacyItem),
            signals = emptyList(),
            inferredGenreMap = mapOf(legacyItem.uniqueKey to setOf(28, 878)),
            selectedMood = MoodVibe.AUTO,
            timeWindow = TimeMoodWindow.EVENING
        )
        assertEquals(null, legacyItem.genreIds)
        assertEquals(1, ranked.size)
        assertEquals(999, ranked.first().item.id)
        assertTrue(legacyItem.safeGenreIds.isEmpty())
    }

    @Test
    fun `watching Hindi comedy drama TV show promotes seeded similar Hindi TV series and Because You Watched row`() {
        val now = 1_750_000_000_000L
        val gullak = HomeMediaItem(
            id = 201,
            title = "Gullak",
            overview = "A heartwarming Hindi slice of life comedy drama series.",
            posterPath = "/gullak.jpg",
            backdropPath = "/gullak_bg.jpg",
            releaseDate = "2019-06-27",
            voteAverage = 9.1,
            voteCount = 120,
            isTv = true,
            genreIds = listOf(35, 18),
            originalLanguage = "hi"
        )
        val kotaFactory = HomeMediaItem(
            id = 202,
            title = "Kota Factory",
            overview = "Students preparing for exams in Kota.",
            posterPath = "/kota.jpg",
            backdropPath = "/kota_bg.jpg",
            releaseDate = "2019-04-16",
            voteAverage = 8.9,
            voteCount = 240,
            isTv = true,
            genreIds = listOf(18, 35),
            originalLanguage = "hi"
        )
        val mirzapur = HomeMediaItem(
            id = 203,
            title = "Mirzapur",
            overview = "Crime thriller in Uttar Pradesh.",
            posterPath = "/mirzapur.jpg",
            backdropPath = "/mirzapur_bg.jpg",
            releaseDate = "2018-11-16",
            voteAverage = 8.4,
            voteCount = 300,
            isTv = true,
            genreIds = listOf(80, 18),
            originalLanguage = "hi"
        )
        val randomActionMovie = sampleItem(
            id = 900,
            title = "Explosions 9",
            genres = listOf(28),
            isTv = false,
            voteAverage = 7.9,
            voteCount = 5000
        )

        val panchayatSignal = UserAffinitySignal(
            uniqueKey = "tv_101342",
            tmdbId = 101342,
            title = "Panchayat (S1:E2)",
            isTv = true,
            genreIds = listOf(35, 18),
            originalLanguage = "hi",
            seededCandidates = listOf(gullak, kotaFactory, mirzapur),
            isWatchAnchored = true,
            hasDetailedEnrichment = true,
            weight = 1.6,
            timestampMs = now - 60_000L
        )

        val ranked = OnDeviceRecommendationScorer.rankRecommendations(
            candidates = listOf(randomActionMovie),
            signals = listOf(panchayatSignal),
            selectedMood = MoodVibe.AUTO,
            timeWindow = TimeMoodWindow.EVENING,
            nowMs = now
        )

        assertTrue("Expected Gullak near top, got ${ranked.map { it.item.title }}", ranked.take(2).any { it.item.id == 201 })
        assertTrue(ranked.first().item.isTv)
        assertTrue(ranked.first().reason.contains("Panchayat", ignoreCase = true) || ranked.first().reason.contains("Hindi", ignoreCase = true))

        val becauseSection = OnDeviceRecommendationScorer.buildBecauseYouWatchedSection(
            signals = listOf(panchayatSignal),
            nowMs = now
        )
        assertEquals("Panchayat", becauseSection?.anchorTitle)
        assertEquals(3, becauseSection?.items?.size)
        assertEquals(201, becauseSection?.items?.first()?.item?.id)
    }

    @Test
    fun `cleanTitleForSearch strips episode and season suffixes cleanly`() {
        assertEquals("Panchayat", OnDeviceRecommendationScorer.cleanTitleForSearch("Panchayat (S1:E2) - Bhoota Ped"))
        assertEquals("Mirzapur", OnDeviceRecommendationScorer.cleanTitleForSearch("Mirzapur - S2E1"))
        assertEquals("Sacred Games", OnDeviceRecommendationScorer.cleanTitleForSearch("Sacred Games Season 2"))
    }

    @Test
    fun `BecauseYouWatched filters out foreign 1970s and talk sitcoms for Indian show Panchayat`() {
        val now = 1_750_000_000_000L
        val mockTheWeek = HomeMediaItem(
            id = 501,
            title = "Mock the Week",
            overview = "British topical panel show.",
            posterPath = "/mock.jpg",
            backdropPath = null,
            releaseDate = "2005-06-05",
            voteAverage = 7.1,
            voteCount = 180,
            isTv = true,
            genreIds = listOf(35, 10767),
            originalLanguage = "en",
            originCountry = listOf("GB")
        )
        val cuckoo = HomeMediaItem(
            id = 502,
            title = "Cuckoo",
            overview = "British comedy.",
            posterPath = "/cuckoo.jpg",
            backdropPath = null,
            releaseDate = "2012-09-25",
            voteAverage = 6.7,
            voteCount = 210,
            isTv = true,
            genreIds = listOf(35),
            originalLanguage = "en",
            originCountry = listOf("GB")
        )
        val maude = HomeMediaItem(
            id = 503,
            title = "Maude",
            overview = "1972 American sitcom.",
            posterPath = "/maude.jpg",
            backdropPath = null,
            releaseDate = "1972-09-12",
            voteAverage = 6.9,
            voteCount = 150,
            isTv = true,
            genreIds = listOf(35),
            originalLanguage = "en",
            originCountry = listOf("US")
        )
        val gullak = HomeMediaItem(
            id = 201,
            title = "Gullak",
            overview = "Heartwarming middle class Indian family comedy drama.",
            posterPath = "/gullak.jpg",
            backdropPath = null,
            releaseDate = "2019-06-27",
            voteAverage = 9.1,
            voteCount = 120,
            isTv = true,
            genreIds = listOf(35, 18),
            originalLanguage = "hi",
            originCountry = listOf("IN")
        )
        val kotaFactory = HomeMediaItem(
            id = 202,
            title = "Kota Factory",
            overview = "Indian drama comedy about coaching students.",
            posterPath = "/kota.jpg",
            backdropPath = null,
            releaseDate = "2019-04-16",
            voteAverage = 8.9,
            voteCount = 240,
            isTv = true,
            genreIds = listOf(18, 35),
            originalLanguage = "hi",
            originCountry = listOf("IN")
        )
        val aspirants = HomeMediaItem(
            id = 204,
            title = "Aspirants",
            overview = "Three UPSC friends in Rajinder Nagar.",
            posterPath = "/aspirants.jpg",
            backdropPath = null,
            releaseDate = "2021-04-07",
            voteAverage = 9.2,
            voteCount = 95,
            isTv = true,
            genreIds = listOf(18),
            originalLanguage = "hi",
            originCountry = listOf("IN")
        )

        val panchayatSignal = UserAffinitySignal(
            uniqueKey = "tv_101342",
            tmdbId = 101342,
            title = "Panchayat",
            isTv = true,
            genreIds = listOf(35, 18),
            releaseYear = 2020,
            originalLanguage = "hi",
            originCountries = listOf("IN"),
            seededCandidates = listOf(mockTheWeek, cuckoo, maude, gullak, kotaFactory, aspirants),
            isWatchAnchored = true,
            hasDetailedEnrichment = true,
            enrichmentVersion = 2,
            weight = 1.8,
            timestampMs = now - 60_000L
        )

        val section = OnDeviceRecommendationScorer.buildBecauseYouWatchedSection(
            signals = listOf(panchayatSignal),
            nowMs = now
        )
        val titles = section?.items?.map { it.item.title }.orEmpty()
        assertEquals(listOf("Gullak", "Kota Factory", "Aspirants"), titles)
    }

    @Test
    fun `BecauseYouWatched switches to newly watched title instead of freezing on older heavy anchor`() {
        val now = 1_750_000_000_000L
        val seed1 = HomeMediaItem(901, "Strange Darling", "", "/sd.jpg", null, "2024-08-23", 6.9, 100, false, listOf(27), "en")
        val seed2 = HomeMediaItem(902, "Ginger Snaps", "", "/gs.jpg", null, "2000-05-18", 7.0, 200, false, listOf(27), "en")
        val seed3 = HomeMediaItem(903, "Southbound", "", "/sb.jpg", null, "2015-02-05", 5.9, 150, false, listOf(27), "en")

        val newSeed1 = HomeMediaItem(911, "Drishyam", "", "/dr.jpg", null, "2015-07-31", 8.2, 500, false, listOf(53, 80), "hi")
        val newSeed2 = HomeMediaItem(912, "Talvar", "", "/tl.jpg", null, "2015-10-02", 8.1, 300, false, listOf(53, 80), "hi")
        val newSeed3 = HomeMediaItem(913, "Ratsasan", "", "/rt.jpg", null, "2018-10-05", 8.3, 400, false, listOf(53, 80), "ta")

        // Old heavily-accumulated anchor (weight 3.5, 15 minutes ago)
        val oldSubstance = UserAffinitySignal(
            uniqueKey = "mv_933260",
            tmdbId = 933260,
            title = "The Substance",
            isTv = false,
            genreIds = listOf(27, 878),
            originalLanguage = "en",
            seededCandidates = listOf(seed1, seed2, seed3),
            isWatchAnchored = true,
            hasDetailedEnrichment = true,
            enrichmentVersion = 2,
            weight = 3.5,
            timestampMs = now - 15 * 60_000L
        )

        // Newly watched movie (single watch, 1 minute ago)
        val freshAndhadhun = UserAffinitySignal(
            uniqueKey = "mv_534780",
            tmdbId = 534780,
            title = "Andhadhun",
            isTv = false,
            genreIds = listOf(53, 80),
            originalLanguage = "hi",
            seededCandidates = listOf(newSeed1, newSeed2, newSeed3),
            isWatchAnchored = true,
            hasDetailedEnrichment = true,
            enrichmentVersion = 2,
            weight = 1.35,
            timestampMs = now - 60_000L
        )

        val section = OnDeviceRecommendationScorer.buildBecauseYouWatchedSection(
            signals = listOf(oldSubstance, freshAndhadhun),
            nowMs = now
        )
        assertEquals("Andhadhun", section?.anchorTitle)
    }
}
