package com.oam.zenithmovies.assistant

import com.oam.zenithmovies.assistant.data.GenreDictionary
import com.oam.zenithmovies.assistant.domain.ConversationContextManager
import com.oam.zenithmovies.assistant.domain.LocalMovieLibrary
import com.oam.zenithmovies.assistant.domain.LocalMovieRecord
import com.oam.zenithmovies.assistant.domain.MovieSearchEngine
import com.oam.zenithmovies.assistant.domain.OnlineMovieDiscoveryEngine
import com.oam.zenithmovies.assistant.domain.QueryIntentType
import com.oam.zenithmovies.assistant.domain.QueryParser
import com.oam.zenithmovies.assistant.domain.RecommendationEngine
import com.oam.zenithmovies.assistant.domain.SortPreference
import com.oam.zenithmovies.data.api.TmdbApiService
import com.oam.zenithmovies.data.repository.FeedCacheManager
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList

class ZenithAssistantTest {

    private fun buildSampleLibrary(): LocalMovieLibrary {
        val records = listOf(
            LocalMovieRecord(
                id = 1,
                title = "Satan's Slaves",
                overview = "A terrifying supernatural haunting unfolds inside a family home in rural Indonesia.",
                tagline = "The mother is back.",
                posterPath = "/satans.jpg",
                backdropPath = null,
                releaseDate = "2017-09-28",
                releaseYear = 2017,
                voteAverage = 7.4,
                voteCount = 950,
                popularity = 42.0,
                genreIds = setOf(GenreDictionary.HORROR.id, GenreDictionary.MYSTERY.id),
                genreNames = listOf("Horror", "Mystery"),
                originCountryCodes = setOf("ID"),
                productionCountryNames = setOf("Indonesia"),
                castNames = listOf("Tara Basro", "Bront Palarae"),
                directorNames = listOf("Joko Anwar"),
                originalLanguage = "id",
                hasFullDetailsCached = true
            ),
            LocalMovieRecord(
                id = 2,
                title = "Sewu Dino",
                overview = "A young woman faces an ancient demonic curse and possession ritual.",
                tagline = "A thousand days of terror.",
                posterPath = "/sewu.jpg",
                backdropPath = null,
                releaseDate = "2023-04-19",
                releaseYear = 2023,
                voteAverage = 7.1,
                voteCount = 320,
                popularity = 28.0,
                genreIds = setOf(GenreDictionary.HORROR.id),
                genreNames = listOf("Horror"),
                originCountryCodes = setOf("ID"),
                productionCountryNames = setOf("Indonesia"),
                castNames = listOf("Mikha Tambayong"),
                directorNames = listOf("Kimo Stamboel"),
                originalLanguage = "id",
                hasFullDetailsCached = true
            ),
            LocalMovieRecord(
                id = 3,
                title = "The Chaser",
                overview = "A disgraced cop hunts a ruthless serial killer across Seoul in a gritty psychological thriller.",
                tagline = "",
                posterPath = "/chaser.jpg",
                backdropPath = null,
                releaseDate = "2008-02-14",
                releaseYear = 2008,
                voteAverage = 7.9,
                voteCount = 1400,
                popularity = 55.0,
                genreIds = setOf(GenreDictionary.THRILLER.id, GenreDictionary.CRIME.id),
                genreNames = listOf("Thriller", "Crime"),
                originCountryCodes = setOf("KR"),
                productionCountryNames = setOf("South Korea"),
                castNames = listOf("Kim Yoon-seok", "Ha Jung-woo"),
                directorNames = listOf("Na Hong-jin"),
                originalLanguage = "ko",
                hasFullDetailsCached = true
            ),
            LocalMovieRecord(
                id = 4,
                title = "Decision to Leave",
                overview = "A detective falls under the spell of a murder suspect during a tense investigation.",
                tagline = "",
                posterPath = "/decision.jpg",
                backdropPath = null,
                releaseDate = "2022-06-29",
                releaseYear = 2022,
                voteAverage = 7.4,
                voteCount = 1200,
                popularity = 62.0,
                genreIds = setOf(GenreDictionary.THRILLER.id, GenreDictionary.MYSTERY.id, GenreDictionary.ROMANCE.id),
                genreNames = listOf("Thriller", "Mystery", "Romance"),
                originCountryCodes = setOf("KR"),
                productionCountryNames = setOf("South Korea"),
                castNames = listOf("Park Hae-il", "Tang Wei"),
                directorNames = listOf("Park Chan-wook"),
                originalLanguage = "ko",
                hasFullDetailsCached = true
            ),
            LocalMovieRecord(
                id = 5,
                title = "Interstellar",
                overview = "Astronauts undertake a space exploration voyage through a wormhole to save humanity.",
                tagline = "Mankind was born on Earth.",
                posterPath = "/interstellar.jpg",
                backdropPath = null,
                releaseDate = "2014-11-05",
                releaseYear = 2014,
                voteAverage = 8.4,
                voteCount = 34000,
                popularity = 210.0,
                genreIds = setOf(GenreDictionary.SCIENCE_FICTION.id, GenreDictionary.ADVENTURE.id, GenreDictionary.DRAMA.id),
                genreNames = listOf("Science Fiction", "Adventure", "Drama"),
                originCountryCodes = setOf("US", "GB"),
                productionCountryNames = setOf("United States of America", "United Kingdom"),
                castNames = listOf("Matthew McConaughey", "Anne Hathaway"),
                directorNames = listOf("Christopher Nolan"),
                originalLanguage = "en",
                hasFullDetailsCached = true
            ),
            LocalMovieRecord(
                id = 6,
                title = "Ring",
                overview = "A journalist investigates a cursed videotape causing supernatural deaths across Japan.",
                tagline = "",
                posterPath = "/ringu.jpg",
                backdropPath = null,
                releaseDate = "1998-01-31",
                releaseYear = 1998,
                voteAverage = 7.2,
                voteCount = 1950,
                popularity = 39.0,
                genreIds = setOf(GenreDictionary.HORROR.id, GenreDictionary.MYSTERY.id),
                genreNames = listOf("Horror", "Mystery"),
                originCountryCodes = setOf("JP"),
                productionCountryNames = setOf("Japan"),
                castNames = listOf("Nanako Matsushima"),
                directorNames = listOf("Hideo Nakata"),
                originalLanguage = "ja",
                hasFullDetailsCached = true
            ),
            LocalMovieRecord(
                id = 7,
                title = "Ju-On: The Grudge 2024",
                overview = "A supernatural curse haunts a Tokyo home.",
                tagline = "",
                posterPath = "/juon24.jpg",
                backdropPath = null,
                releaseDate = "2024-05-10",
                releaseYear = 2024,
                voteAverage = 6.9,
                voteCount = 240,
                popularity = 31.0,
                genreIds = setOf(GenreDictionary.HORROR.id),
                genreNames = listOf("Horror"),
                originCountryCodes = setOf("JP"),
                productionCountryNames = setOf("Japan"),
                castNames = listOf("Yuko Takeuchi"),
                directorNames = listOf("Takashi Shimizu"),
                originalLanguage = "ja",
                hasFullDetailsCached = true
            ),
            LocalMovieRecord(
                id = 8,
                title = "Top Gun: Maverick",
                overview = "Pete Mitchell trains a new squad of pilots for an intense military mission.",
                tagline = "",
                posterPath = "/maverick.jpg",
                backdropPath = null,
                releaseDate = "2022-05-24",
                releaseYear = 2022,
                voteAverage = 8.2,
                voteCount = 8900,
                popularity = 180.0,
                genreIds = setOf(GenreDictionary.ACTION.id, GenreDictionary.DRAMA.id),
                genreNames = listOf("Action", "Drama"),
                originCountryCodes = setOf("US"),
                productionCountryNames = setOf("United States of America"),
                castNames = listOf("Tom Cruise", "Miles Teller"),
                directorNames = listOf("Joseph Kosinski"),
                originalLanguage = "en",
                hasFullDetailsCached = true
            ),
            LocalMovieRecord(
                id = 9,
                title = "Madgaon Express",
                overview = "Three childhood friends go on a chaotic road trip comedy in Goa.",
                tagline = "",
                posterPath = "/madgaon.jpg",
                backdropPath = null,
                releaseDate = "2024-03-22",
                releaseYear = 2024,
                voteAverage = 7.3,
                voteCount = 190,
                popularity = 26.0,
                genreIds = setOf(GenreDictionary.COMEDY.id),
                genreNames = listOf("Comedy"),
                originCountryCodes = setOf("IN"),
                productionCountryNames = setOf("India"),
                castNames = listOf("Divyenndu", "Pratik Gandhi"),
                directorNames = listOf("Kunal Kemmu"),
                originalLanguage = "hi",
                hasFullDetailsCached = true
            ),
            LocalMovieRecord(
                id = 10,
                title = "Hera Pheri",
                overview = "A classic Bollywood comedy involving three eccentric men caught in a ransom plot.",
                tagline = "",
                posterPath = "/hera.jpg",
                backdropPath = null,
                releaseDate = "2000-03-31",
                releaseYear = 2000,
                voteAverage = 7.8,
                voteCount = 520,
                popularity = 18.0,
                genreIds = setOf(GenreDictionary.COMEDY.id, GenreDictionary.CRIME.id),
                genreNames = listOf("Comedy", "Crime"),
                originCountryCodes = setOf("IN"),
                productionCountryNames = setOf("India"),
                castNames = listOf("Akshay Kumar", "Paresh Rawal"),
                directorNames = listOf("Priyadarshan"),
                originalLanguage = "hi",
                hasFullDetailsCached = true
            ),
            LocalMovieRecord(
                id = 11,
                title = "Coherence",
                overview = "Mind-bending psychological mystery where friends face paranoia as reality fractures under a comet.",
                tagline = "",
                posterPath = "/coherence.jpg",
                backdropPath = null,
                releaseDate = "2014-08-06",
                releaseYear = 2014,
                voteAverage = 7.6,
                voteCount = 2600,
                popularity = 22.0,
                genreIds = setOf(GenreDictionary.THRILLER.id, GenreDictionary.SCIENCE_FICTION.id, GenreDictionary.MYSTERY.id),
                genreNames = listOf("Thriller", "Science Fiction", "Mystery"),
                originCountryCodes = setOf("US"),
                productionCountryNames = setOf("United States of America"),
                castNames = listOf("Emily Baldoni"),
                directorNames = listOf("James Ward Byrkit"),
                originalLanguage = "en",
                hasFullDetailsCached = true
            ),
            LocalMovieRecord(
                id = 12,
                title = "Unclassified Korean Language Film",
                overview = "A thrilling chase without country metadata stored locally.",
                tagline = "",
                posterPath = "/nocountry.jpg",
                backdropPath = null,
                releaseDate = "2023-09-01",
                releaseYear = 2023,
                voteAverage = 7.5,
                voteCount = 300,
                popularity = 40.0,
                genreIds = setOf(GenreDictionary.THRILLER.id),
                genreNames = listOf("Thriller"),
                originCountryCodes = emptySet(),
                productionCountryNames = emptySet(),
                castNames = emptyList(),
                directorNames = emptyList(),
                originalLanguage = "ko",
                hasFullDetailsCached = false
            )
        )
        return MovieSearchEngine.buildLibraryFromRecords(records)
    }

    @Test
    fun `query 1 - Give me Indonesian horror movies`() {
        val lib = buildSampleLibrary()
        val parsed = QueryParser.parse("Give me Indonesian horror movies.", lib.actorLookup, lib.directorLookup)
        assertEquals("ID", parsed.filters.country?.isoCode)
        assertTrue(GenreDictionary.HORROR.id in parsed.filters.allGenreIds)

        val result = RecommendationEngine.recommend(lib.movies, parsed.filters)
        assertEquals(2, result.totalMatchedCount)
        assertTrue(result.items.all { "ID" in it.movie.originCountryCodes })
    }

    @Test
    fun `query 2 - Show me Korean thriller movies never guesses from language`() {
        val lib = buildSampleLibrary()
        val parsed = QueryParser.parse("Show me Korean thriller movies.", lib.actorLookup, lib.directorLookup)
        assertEquals("KR", parsed.filters.country?.isoCode)
        assertTrue(GenreDictionary.THRILLER.id in parsed.filters.allGenreIds)

        val result = RecommendationEngine.recommend(lib.movies, parsed.filters)
        assertEquals(listOf(3, 4), result.items.map { it.movie.id }.sorted())
        assertFalse(
            "Must NOT match movie with ko language but empty country metadata",
            result.items.any { it.movie.id == 12 }
        )
    }

    @Test
    fun `query 3 - Suggest science fiction movies`() {
        val lib = buildSampleLibrary()
        val parsed = QueryParser.parse("Suggest science fiction movies.", lib.actorLookup, lib.directorLookup)
        assertTrue(GenreDictionary.SCIENCE_FICTION.id in parsed.filters.allGenreIds)

        val result = RecommendationEngine.recommend(lib.movies, parsed.filters)
        assertTrue(result.items.any { it.movie.id == 5 })
        assertTrue(result.items.all { GenreDictionary.SCIENCE_FICTION.id in it.movie.genreIds })
    }

    @Test
    fun `query 4 - Give me Japanese supernatural horror movies`() {
        val lib = buildSampleLibrary()
        val parsed = QueryParser.parse("Give me Japanese supernatural horror movies.", lib.actorLookup, lib.directorLookup)
        assertEquals("JP", parsed.filters.country?.isoCode)
        assertTrue(GenreDictionary.HORROR.id in parsed.filters.allGenreIds)
        assertTrue(parsed.filters.keywords.any { it.canonicalName == "Supernatural" })

        val result = RecommendationEngine.recommend(lib.movies, parsed.filters)
        assertEquals(2, result.totalMatchedCount)
        assertTrue(result.items.all { "JP" in it.movie.originCountryCodes && GenreDictionary.HORROR.id in it.movie.genreIds })
    }

    @Test
    fun `query 5 - Show me action movies released after 2020`() {
        val lib = buildSampleLibrary()
        val parsed = QueryParser.parse("Show me action movies released after 2020.", lib.actorLookup, lib.directorLookup)
        assertTrue(GenreDictionary.ACTION.id in parsed.filters.allGenreIds)
        assertEquals(2021, parsed.filters.yearFilter?.minYear)

        val result = RecommendationEngine.recommend(lib.movies, parsed.filters)
        assertEquals(listOf(8), result.items.map { it.movie.id })
    }

    @Test
    fun `query 6 - Movies starring Tom Cruise and unknown actors rejected safely`() {
        val lib = buildSampleLibrary()
        val parsed = QueryParser.parse("Movies starring Tom Cruise.", lib.actorLookup, lib.directorLookup)
        assertEquals(listOf("Tom Cruise"), parsed.filters.actors)
        assertNull(parsed.unmatchedPersonHint)

        val result = RecommendationEngine.recommend(lib.movies, parsed.filters)
        assertEquals(listOf(8), result.items.map { it.movie.id })

        // Unknown person should NOT invent a fake actor filter
        val unknownParsed = QueryParser.parse("Movies starring Some Unknown Person.", lib.actorLookup, lib.directorLookup)
        assertTrue(unknownParsed.filters.actors.isEmpty())
        assertEquals("some unknown person", unknownParsed.unmatchedPersonHint)

        // Generic "Indian actors" should resolve Country=India rather than an actor name
        val genericParsed = QueryParser.parse("Horror movies starring Indian actors.", lib.actorLookup, lib.directorLookup)
        assertEquals("IN", genericParsed.filters.country?.isoCode)
        assertTrue(genericParsed.filters.actors.isEmpty())
        assertNull(genericParsed.unmatchedPersonHint)

        // Known director query works too
        val directorParsed = QueryParser.parse("Movies directed by Christopher Nolan", lib.actorLookup, lib.directorLookup)
        assertEquals(listOf("Christopher Nolan"), directorParsed.filters.directors)
        assertEquals(listOf(5), RecommendationEngine.recommend(lib.movies, directorParsed.filters).items.map { it.movie.id })
    }

    @Test
    fun `query 7 - Latest Bollywood comedy movies sorts newest Indian comedies first`() {
        val lib = buildSampleLibrary()
        val parsed = QueryParser.parse("Latest Bollywood comedy movies.", lib.actorLookup, lib.directorLookup)
        assertEquals("IN", parsed.filters.country?.isoCode)
        assertTrue(GenreDictionary.COMEDY.id in parsed.filters.allGenreIds)
        assertEquals(SortPreference.LATEST_RELEASE, parsed.filters.sortPreference)

        val result = RecommendationEngine.recommend(lib.movies, parsed.filters)
        assertEquals(listOf(9, 10), result.items.map { it.movie.id })
    }

    @Test
    fun `query 8 - Underrated psychological thrillers prioritizes hidden gems`() {
        val lib = buildSampleLibrary()
        val parsed = QueryParser.parse("Underrated psychological thrillers.", lib.actorLookup, lib.directorLookup)
        assertTrue(GenreDictionary.THRILLER.id in parsed.filters.allGenreIds)
        assertEquals(SortPreference.UNDERRATED, parsed.filters.sortPreference)
        assertTrue(parsed.filters.keywords.isNotEmpty())

        val result = RecommendationEngine.recommend(lib.movies, parsed.filters)
        assertTrue(result.items.isNotEmpty())
        assertTrue(result.items.all { GenreDictionary.THRILLER.id in it.movie.genreIds })
        assertTrue(result.items.any { it.movie.id == 11 })
    }

    @Test
    fun `query 9 - Show me movies between 2015 and 2022`() {
        val lib = buildSampleLibrary()
        val parsed = QueryParser.parse("Show me movies between 2015 and 2022.", lib.actorLookup, lib.directorLookup)
        assertEquals(2015, parsed.filters.yearFilter?.minYear)
        assertEquals(2022, parsed.filters.yearFilter?.maxYear)

        val result = RecommendationEngine.recommend(lib.movies, parsed.filters)
        assertTrue(result.items.isNotEmpty())
        assertTrue(result.items.all { (it.movie.releaseYear ?: 0) in 2015..2022 })
    }

    @Test
    fun `query 10 - Give me space exploration movies`() {
        val lib = buildSampleLibrary()
        val parsed = QueryParser.parse("Give me space exploration movies.", lib.actorLookup, lib.directorLookup)
        assertTrue(GenreDictionary.SCIENCE_FICTION.id in parsed.filters.allGenreIds)
        assertTrue(parsed.filters.keywords.any { it.canonicalName == "Space Exploration" })

        val result = RecommendationEngine.recommend(lib.movies, parsed.filters)
        assertEquals(listOf(5), result.items.map { it.movie.id })
    }

    @Test
    fun `queries 11 and 12 - Conversation context preserves genre, country, and year across follow-ups`() {
        val lib = buildSampleLibrary()
        val ctx = ConversationContextManager()

        // Turn 1: Give me Indonesian horror movies
        val p1 = QueryParser.parse("Give me Indonesian horror movies.", lib.actorLookup, lib.directorLookup, ctx.hasActiveContext)
        val f1 = ctx.applyParsedTurn(p1)
        assertEquals("ID", f1.country?.isoCode)
        assertTrue(GenreDictionary.HORROR.id in f1.allGenreIds)

        // Turn 2 (Query 11): Only show movies released after 2023 -> preserves ID + Horror, adds >2023
        val p2 = QueryParser.parse("Only show movies released after 2023.", lib.actorLookup, lib.directorLookup, ctx.hasActiveContext)
        assertEquals(QueryIntentType.REFINE_FILTER, p2.intent)
        val f2 = ctx.applyParsedTurn(p2)
        assertEquals("ID", f2.country?.isoCode)
        assertTrue(GenreDictionary.HORROR.id in f2.allGenreIds)
        assertEquals(2024, f2.yearFilter?.minYear)

        // No 2024+ Indonesian horror in library -> must return empty + helpful alternatives (not unrelated results)
        val emptyRes = RecommendationEngine.recommend(lib.movies, f2)
        assertTrue(emptyRes.items.isEmpty())
        assertTrue(emptyRes.suggestedAlternatives.isNotEmpty())

        // Turn 3 (Query 12): What about Japanese movies? -> switches country to JP while keeping Horror + >2023
        val p3 = QueryParser.parse("What about Japanese movies?", lib.actorLookup, lib.directorLookup, ctx.hasActiveContext)
        assertEquals(QueryIntentType.CHANGE_COUNTRY, p3.intent)
        val f3 = ctx.applyParsedTurn(p3)
        assertEquals("JP", f3.country?.isoCode)
        assertTrue(GenreDictionary.HORROR.id in f3.allGenreIds)
        assertEquals(2024, f3.yearFilter?.minYear)

        val jp2024Res = RecommendationEngine.recommend(lib.movies, f3)
        assertEquals(listOf(7), jp2024Res.items.map { it.movie.id })

        // Reset clears active session state cleanly
        ctx.reset()
        assertFalse(ctx.hasActiveContext)
        assertFalse(ctx.activeFilters.hasAnyFilter)
    }

    @Test
    fun `fuzzy matching repairs misspelled nationalities and genres`() {
        val lib = buildSampleLibrary()
        val parsed = QueryParser.parse("Indonesion horor movies", lib.actorLookup, lib.directorLookup)
        assertEquals("ID", parsed.filters.country?.isoCode)
        assertTrue(GenreDictionary.HORROR.id in parsed.filters.allGenreIds)

        val result = RecommendationEngine.recommend(lib.movies, parsed.filters)
        assertEquals(2, result.totalMatchedCount)
    }

    @Test
    fun `mood based discovery maps disturbing, blow my mind, and relaxing queries`() {
        val lib = buildSampleLibrary()

        val mindBlow = QueryParser.parse("movies that will blow my mind", lib.actorLookup, lib.directorLookup)
        assertEquals("Mind-Bending", mindBlow.filters.mood?.label)
        val mindResults = RecommendationEngine.recommend(lib.movies, mindBlow.filters)
        assertTrue(mindResults.items.any { it.movie.id == 5 || it.movie.id == 11 })

        val disturbing = QueryParser.parse("I want something disturbing", lib.actorLookup, lib.directorLookup)
        assertEquals("Disturbing & Intense", disturbing.filters.mood?.label)
        val disturbingResults = RecommendationEngine.recommend(lib.movies, disturbing.filters)
        assertTrue(disturbingResults.items.isNotEmpty())

        val relaxing = QueryParser.parse("something relaxing", lib.actorLookup, lib.directorLookup)
        assertEquals("Relaxing & Feel-Good", relaxing.filters.mood?.label)
        val relaxingResults = RecommendationEngine.recommend(lib.movies, relaxing.filters)
        assertTrue(relaxingResults.items.any { it.movie.id == 9 || it.movie.id == 10 })
    }

    @Test
    fun `offline cache snapshot loads disk movie details and paged movies without network`() {
        val tempDir = Files.createTempDirectory("zenith_offline_assistant_test").toFile()
        try {
            File(tempDir, "movie_101.json").writeText(
                """
                {
                  "id": 101,
                  "title": "Exhuma",
                  "overview": "Shamans confront an ominous supernatural grave in Korea.",
                  "poster_path": "/exhuma.jpg",
                  "release_date": "2024-02-22",
                  "vote_average": 7.7,
                  "vote_count": 620,
                  "popularity": 74.5,
                  "original_language": "ko",
                  "origin_country": ["KR"],
                  "production_countries": [{"iso_3166_1": "KR", "name": "South Korea"}],
                  "genres": [{"id": 27, "name": "Horror"}, {"id": 9648, "name": "Mystery"}],
                  "credits": {
                    "cast": [{"id": 1, "name": "Choi Min-sik", "character": "Sang-deok"}],
                    "crew": [{"id": 2, "name": "Jang Jae-hyun", "job": "Director", "department": "Directing"}]
                  }
                }
                """.trimIndent()
            )
            File(tempDir, "paged_movies_US_28_1.json").writeText(
                """
                [
                  {
                    "id": 202,
                    "title": "The Raid",
                    "overview": "An elite police squad fights through a Jakarta tenement.",
                    "poster_path": "/raid.jpg",
                    "release_date": "2011-09-08",
                    "vote_average": 7.6,
                    "vote_count": 3100,
                    "popularity": 45.0,
                    "genre_ids": [28, 53],
                    "origin_country": ["ID"],
                    "original_language": "id"
                  }
                ]
                """.trimIndent()
            )

            val snapshot = FeedCacheManager.readOfflineMovieSnapshot(overrideCacheDir = tempDir)
            val lib = MovieSearchEngine.buildLibraryFromSnapshot(snapshot)

            assertEquals(2, lib.movies.size)
            assertNotNull(lib.actorLookup["choi min-sik"])
            assertNotNull(lib.directorLookup["jang jae-hyun"])

            val krHorror = QueryParser.parse("Korean supernatural horror movies", lib.actorLookup, lib.directorLookup)
            val res = RecommendationEngine.recommend(lib.movies, krHorror.filters)
            assertEquals(listOf(101), res.items.map { it.movie.id })

            val idAction = QueryParser.parse("Indonesian action movies", lib.actorLookup, lib.directorLookup)
            val idRes = RecommendationEngine.recommend(lib.movies, idAction.filters)
            assertEquals(listOf(202), idRes.items.map { it.movie.id })
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `regression - horror movies never false-matches Japanese and clears prior country context`() {
        val ctx = ConversationContextManager()

        // First ask Japanese Horror
        val p1 = QueryParser.parse("Japanese Horror", hasActiveSessionContext = ctx.hasActiveContext)
        ctx.applyParsedTurn(p1)
        assertEquals("JP", ctx.activeFilters.country?.isoCode)

        // Next ask plain "horror movies" -> must NOT match "jhorror" fuzzy target and must clear Japanese country
        val p2 = QueryParser.parse("horror movies", hasActiveSessionContext = ctx.hasActiveContext)
        assertNull("Plain 'horror movies' must never trigger country JP", p2.filters.country)
        assertEquals(QueryIntentType.DISCOVER, p2.intent)
        val after = ctx.applyParsedTurn(p2)
        assertNull(after.country)
        assertTrue(GenreDictionary.HORROR.id in after.allGenreIds)

        // Explicit "All Horror movies" also resets scope cleanly
        ctx.applyParsedTurn(p1)
        val p3 = QueryParser.parse("All Horror movies", hasActiveSessionContext = ctx.hasActiveContext)
        assertEquals(QueryIntentType.DISCOVER, p3.intent)
        assertNull(ctx.applyParsedTurn(p3).country)
    }

    @Test
    fun `human conversational queries - decades, languages, similarity, and un-cued actors`() {
        val p90s = QueryParser.parse("90s horror movies")
        assertEquals(1990, p90s.filters.yearFilter?.minYear)
        assertEquals(1999, p90s.filters.yearFilter?.maxYear)
        assertTrue(GenreDictionary.HORROR.id in p90s.filters.allGenreIds)

        val pHindi = QueryParser.parse("Hindi horror movies")
        assertEquals("hi", pHindi.filters.language?.isoCode)
        assertNull("Must never guess country from Hindi language", pHindi.filters.country)
        assertTrue(GenreDictionary.HORROR.id in pHindi.filters.allGenreIds)

        val pLike = QueryParser.parse("movies like Inception")
        assertEquals("Inception", pLike.filters.similarToTitle)

        val pActor = QueryParser.parse("Tom Cruise action movies")
        assertEquals("Tom Cruise", pActor.filters.personQuery)
        assertTrue(GenreDictionary.ACTION.id in pActor.filters.allGenreIds)
    }

    @Test
    fun `online TMDB engine handles country, keyword, cast, similarity, year ranges, and offline fallback`() = runBlocking {
        val recordedRequests = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val full = "${req.url.encodedPath}?${req.url.encodedQuery.orEmpty()}"
                recordedRequests.add(full)
                val body = when {
                    full.contains("/search/person") && full.contains("Tom%20Cruise") -> """
                        {"page":1,"total_pages":1,"total_results":1,"results":[{"id":500,"name":"Tom Cruise","known_for_department":"Acting","popularity":90.0}]}
                    """.trimIndent()
                    full.contains("/search/person") && full.contains("Christopher%20Nolan") -> """
                        {"page":1,"total_pages":1,"total_results":1,"results":[{"id":525,"name":"Christopher Nolan","known_for_department":"Directing","popularity":85.0}]}
                    """.trimIndent()
                    full.contains("/search/keyword") -> """
                        {"page":1,"total_pages":1,"total_results":1,"results":[{"id":6152,"name":"supernatural"}]}
                    """.trimIndent()
                    full.contains("/search/movie") && full.contains("Inception") -> """
                        {"page":1,"total_pages":1,"total_results":1,"results":[{"id":27205,"title":"Inception","poster_path":"/inc.jpg","release_date":"2010-07-15","vote_average":8.4,"vote_count":36000}]}
                    """.trimIndent()
                    full.contains("/movie/27205") -> """
                        {"id":27205,"title":"Inception","recommendations":{"page":1,"total_pages":1,"total_results":1,"results":[{"id":157336,"title":"Interstellar","overview":"Space voyage.","poster_path":"/int.jpg","release_date":"2014-11-05","vote_average":8.4,"vote_count":34000,"genre_ids":[12,18,878]}]}}
                    """.trimIndent()
                    full.contains("with_origin_country=ID") -> """
                        {"page":1,"total_pages":1,"total_results":2,"results":[
                          {"id":445651,"title":"Impetigore","overview":"A village curse in Indonesia.","poster_path":"/imp.jpg","release_date":"2019-10-17","vote_average":7.0,"vote_count":420,"popularity":35.0,"genre_ids":[27,53]},
                          {"id":480241,"title":"Satan's Slaves","overview":"Supernatural terror.","poster_path":"/ss.jpg","release_date":"2017-09-28","vote_average":7.4,"vote_count":950,"popularity":42.0,"genre_ids":[27,9648]}
                        ]}
                    """.trimIndent()
                    full.contains("with_origin_country=JP") && full.contains("with_keywords=6152") -> """
                        {"page":1,"total_pages":1,"total_results":1,"results":[
                          {"id":2671,"title":"Ring","overview":"Cursed videotape haunts viewers.","poster_path":"/ring.jpg","release_date":"1998-01-31","vote_average":7.2,"vote_count":1950,"popularity":39.0,"genre_ids":[27,9648]}
                        ]}
                    """.trimIndent()
                    full.contains("with_cast=500") || full.contains("with_people=500") -> """
                        {"page":1,"total_pages":1,"total_results":1,"results":[
                          {"id":361743,"title":"Top Gun: Maverick","overview":"Maverick flies again.","poster_path":"/tgm.jpg","release_date":"2022-05-24","vote_average":8.2,"vote_count":8900,"popularity":180.0,"genre_ids":[28,18]}
                        ]}
                    """.trimIndent()
                    full.contains("with_crew=525") -> """
                        {"page":1,"total_pages":1,"total_results":1,"results":[
                          {"id":872585,"title":"Oppenheimer","overview":"Story of J. Robert Oppenheimer.","poster_path":"/opp.jpg","release_date":"2023-07-19","vote_average":8.1,"vote_count":9500,"popularity":140.0,"genre_ids":[18,36]}
                        ]}
                    """.trimIndent()
                    else -> """{"page":1,"total_pages":1,"total_results":0,"results":[]}"""
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val mockApi = Retrofit.Builder()
            .baseUrl("https://api.themoviedb.org/3/")
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(TmdbApiService::class.java)

        val engine = OnlineMovieDiscoveryEngine(api = mockApi)

        // 1. Live Indonesian Horror
        val idParsed = QueryParser.parse("Give me Indonesian horror movies")
        val idOutcome = engine.discover(idParsed.filters)
        assertTrue(idOutcome.usedLiveNetwork)
        assertEquals(2, idOutcome.result.totalMatchedCount)
        assertTrue(recordedRequests.any { it.contains("with_origin_country=ID") && it.contains("with_genres=27") })

        // 2. Live Japanese Supernatural Horror (resolves TMDB keyword 6152)
        val jpSupParsed = QueryParser.parse("Give me Japanese supernatural horror movies")
        val jpOutcome = engine.discover(jpSupParsed.filters)
        assertEquals(listOf(2671), jpOutcome.result.items.map { it.movie.id })
        assertTrue(recordedRequests.any { it.contains("with_keywords=6152") && it.contains("with_origin_country=JP") })

        // 3. Live Tom Cruise action movies (even un-cued natural query)
        val tcParsed = QueryParser.parse("Tom Cruise action movies")
        val tcOutcome = engine.discover(tcParsed.filters)
        assertEquals("Tom Cruise", tcOutcome.resolvedPersonName)
        assertEquals(listOf(361743), tcOutcome.result.items.map { it.movie.id })

        // 4. Live Director query
        val nolanParsed = QueryParser.parse("Movies directed by Christopher Nolan")
        val nolanOutcome = engine.discover(nolanParsed.filters, nolanParsed.unmatchedPersonHint)
        assertEquals("Christopher Nolan", nolanOutcome.resolvedPersonName)
        assertEquals(listOf(872585), nolanOutcome.result.items.map { it.movie.id })

        // 5. Live Movies Like <Title>
        val likeParsed = QueryParser.parse("movies like Inception")
        val likeOutcome = engine.discover(likeParsed.filters)
        assertEquals("Inception", likeOutcome.resolvedAnchorTitle)
        assertEquals(listOf(157336), likeOutcome.result.items.map { it.movie.id })

        // 6. Real-time online-only: when TMDB fails, return clean networkErrorMessage with zero offline cache results
        val failingClient = OkHttpClient.Builder()
            .addInterceptor { throw IOException("No network") }
            .build()
        val failingApi = Retrofit.Builder()
            .baseUrl("https://api.themoviedb.org/3/")
            .client(failingClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(TmdbApiService::class.java)
        val offlineEngine = OnlineMovieDiscoveryEngine(api = failingApi)
        val errorOutcome = offlineEngine.discover(idParsed.filters)
        assertFalse(errorOutcome.usedLiveNetwork)
        assertTrue(errorOutcome.result.items.isEmpty())
        assertNotNull(errorOutcome.networkErrorMessage)
    }

    @Test
    fun `iron man movie disambiguates title search over obscure person and ranks Iron Man first`() = runBlocking {
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val full = "${req.url.encodedPath}?${req.url.encodedQuery.orEmpty()}"
                val body = when {
                    full.contains("/search/person") && full.contains("Iron%20Man") -> """
                        {"page":1,"total_pages":1,"total_results":0,"results":[]}
                    """.trimIndent()
                    full.contains("/search/movie") && full.contains("Iron%20Man") -> """
                        {"page":1,"total_pages":2,"total_results":30,"results":[
                          {"id":1726,"title":"Iron Man","overview":"Tony Stark builds an armored suit.","poster_path":"/im1.jpg","release_date":"2008-04-30","vote_average":7.6,"vote_count":26000,"popularity":95.0,"genre_ids":[28,878,12]},
                          {"id":10138,"title":"Iron Man 2","overview":"The world knows Tony Stark is Iron Man.","poster_path":"/im2.jpg","release_date":"2010-04-28","vote_average":6.8,"vote_count":21000,"popularity":70.0,"genre_ids":[28,12,878]},
                          {"id":68721,"title":"Iron Man 3","overview":"Stark faces the Mandarin.","poster_path":"/im3.jpg","release_date":"2013-04-18","vote_average":6.9,"vote_count":22000,"popularity":72.0,"genre_ids":[28,12,878]},
                          {"id":555,"title":"The Man with the Iron Heart","overview":"Unrelated drama.","poster_path":"/other.jpg","release_date":"2017-05-25","vote_average":7.8,"vote_count":400,"popularity":18.0,"genre_ids":[18]}
                        ]}
                    """.trimIndent()
                    else -> """{"page":1,"total_pages":1,"total_results":0,"results":[]}"""
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val mockApi = Retrofit.Builder()
            .baseUrl("https://api.themoviedb.org/3/")
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(TmdbApiService::class.java)

        val engine = OnlineMovieDiscoveryEngine(api = mockApi)
        val parsed = QueryParser.parse("iron man movie")
        assertEquals("Iron Man", parsed.filters.personQuery)

        val outcome = engine.discover(parsed.filters)
        assertTrue(outcome.usedLiveNetwork)
        assertEquals("Iron Man", outcome.effectiveFilters.titleQuery)
        assertNull(outcome.effectiveFilters.personQuery)
        assertEquals(listOf(1726, 68721, 10138, 555), outcome.result.items.map { it.movie.id })
        assertTrue(outcome.hasMoreResults)
    }

    @Test
    fun `pronoun follow-ups and show more pagination preserve person and advance TMDB pages without duplicates`() = runBlocking {
        val ctx = ConversationContextManager()

        // Turn 1: "salman khan"
        val p1 = QueryParser.parse("salman khan", hasActiveSessionContext = ctx.hasActiveContext)
        assertEquals(QueryIntentType.DISCOVER, p1.intent)
        assertEquals("Salman Khan", p1.filters.personQuery)
        val f1 = ctx.applyParsedTurn(p1)
        ctx.syncResolvedFilters(f1.copy(actors = listOf("Salman Khan"), personQuery = null))
        ctx.recordShownMovies(listOf(9001, 9002))
        assertEquals(1, ctx.currentPage)

        // Turn 2: "show more movies of him" -> LOAD_MORE, increments page, preserves Salman Khan & shownMovieIds
        val p2 = QueryParser.parse("show more movies of him", hasActiveSessionContext = ctx.hasActiveContext)
        assertEquals(QueryIntentType.LOAD_MORE, p2.intent)
        assertNull(p2.unmatchedPersonHint)
        val f2 = ctx.applyParsedTurn(p2)
        assertEquals(listOf("Salman Khan"), f2.actors)
        assertEquals(2, ctx.currentPage)
        assertEquals(setOf(9001, 9002), ctx.shownMovieIds)

        // Also check generic continuation cues ("next page", "more like that")
        val pNext = QueryParser.parse("next page", hasActiveSessionContext = ctx.hasActiveContext)
        assertEquals(QueryIntentType.LOAD_MORE, pNext.intent)
        val pLikeThat = QueryParser.parse("more like that", hasActiveSessionContext = ctx.hasActiveContext)
        assertEquals(QueryIntentType.LOAD_MORE, pLikeThat.intent)
        assertNull("Referential 'more like that' must not invent a movie title", pLikeThat.filters.similarToTitle)

        // Turn 3: "his comedy movies" -> REFINE_FILTER, preserves Salman Khan, adds Comedy, resets page to 1
        val p3 = QueryParser.parse("his comedy movies", hasActiveSessionContext = ctx.hasActiveContext)
        assertEquals(QueryIntentType.REFINE_FILTER, p3.intent)
        assertTrue(p3.refersToActivePerson)
        val f3 = ctx.applyParsedTurn(p3)
        assertEquals(listOf("Salman Khan"), f3.actors)
        assertTrue(GenreDictionary.COMEDY.id in f3.allGenreIds)
        assertEquals(1, ctx.currentPage)

        // Turn 4: "his best movies" -> CHANGE_SORT, preserves Salman Khan & Comedy, applies TOP_RATED
        val p4 = QueryParser.parse("his best movies", hasActiveSessionContext = ctx.hasActiveContext)
        assertEquals(QueryIntentType.CHANGE_SORT, p4.intent)
        val f4 = ctx.applyParsedTurn(p4)
        assertEquals(listOf("Salman Khan"), f4.actors)
        assertEquals(SortPreference.TOP_RATED, f4.sortPreference)

        // Online paged engine test: page 1 -> page 2 returns distinct movies with hasMoreResults
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val full = "${req.url.encodedPath}?${req.url.encodedQuery.orEmpty()}"
                val body = when {
                    full.contains("/search/person") && full.contains("Salman") -> """
                        {"page":1,"total_pages":1,"total_results":1,"results":[{"id":42802,"name":"Salman Khan","known_for_department":"Acting","popularity":85.0}]}
                    """.trimIndent()
                    full.contains("page=1") -> """
                        {"page":1,"total_pages":2,"total_results":4,"results":[
                          {"id":9001,"title":"Bajrangi Bhaijaan","overview":"Heartwarming journey.","poster_path":"/bb.jpg","release_date":"2015-07-17","vote_average":7.8,"vote_count":500,"popularity":40.0,"genre_ids":[18]},
                          {"id":9002,"title":"Tiger 3","overview":"Action spy mission.","poster_path":"/t3.jpg","release_date":"2023-11-12","vote_average":6.1,"vote_count":150,"popularity":35.0,"genre_ids":[28,53]}
                        ]}
                    """.trimIndent()
                    full.contains("page=2") -> """
                        {"page":2,"total_pages":2,"total_results":4,"results":[
                          {"id":9002,"title":"Tiger 3","overview":"Action spy mission.","poster_path":"/t3.jpg","release_date":"2023-11-12","vote_average":6.1,"vote_count":150,"popularity":35.0,"genre_ids":[28,53]},
                          {"id":9003,"title":"Sultan","overview":"Wrestling comeback.","poster_path":"/sul.jpg","release_date":"2016-07-06","vote_average":7.1,"vote_count":300,"popularity":32.0,"genre_ids":[18,28]}
                        ]}
                    """.trimIndent()
                    else -> """{"page":3,"total_pages":2,"total_results":4,"results":[]}"""
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val mockApi = Retrofit.Builder()
            .baseUrl("https://api.themoviedb.org/3/")
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(TmdbApiService::class.java)

        val engine = OnlineMovieDiscoveryEngine(api = mockApi)
        val initialOutcome = engine.discover(f1, page = 1, excludeMovieIds = emptySet())
        assertEquals(listOf(9001, 9002), initialOutcome.result.items.map { it.movie.id })
        assertTrue(initialOutcome.hasMoreResults)

        val page2Outcome = engine.discover(initialOutcome.effectiveFilters, page = 2, excludeMovieIds = setOf(9001, 9002))
        assertEquals(listOf(9003), page2Outcome.result.items.map { it.movie.id })
        assertFalse(page2Outcome.hasMoreResults)
    }

    @Test
    fun `adversarial hard human queries never crash or invent false people, countries, or duplicates`() {
        // 1. Idioms after "of" / "with" must never invent actors
        val allTime = QueryParser.parse("best action movies of all time")
        assertNull(allTime.filters.personQuery)
        assertNull(allTime.unmatchedPersonHint)
        assertTrue(GenreDictionary.ACTION.id in allTime.filters.allGenreIds)
        assertEquals(SortPreference.TOP_RATED, allTime.filters.sortPreference)

        val withFamily = QueryParser.parse("movies to watch with family")
        assertNull(withFamily.filters.personQuery)
        assertNull(withFamily.unmatchedPersonHint)
        assertTrue(GenreDictionary.FAMILY.id in withFamily.filters.allGenreIds)

        val plotTwist = QueryParser.parse("movies with plot twist")
        assertNull(plotTwist.filters.personQuery)
        assertNull(plotTwist.unmatchedPersonHint)
        assertEquals("Mind-Bending", plotTwist.filters.mood?.label)

        val goodEnding = QueryParser.parse("movies with good ending")
        assertNull(goodEnding.unmatchedPersonHint)

        // 2. Punctuated decades, hyphenated ranges, and relative year phrases
        val q90s = QueryParser.parse("90's horror movies")
        assertEquals(1990, q90s.filters.yearFilter?.minYear)
        assertEquals(1999, q90s.filters.yearFilter?.maxYear)
        assertTrue(GenreDictionary.HORROR.id in q90s.filters.allGenreIds)

        val qRange = QueryParser.parse("2020-2025 korean thrillers")
        assertEquals(2020, qRange.filters.yearFilter?.minYear)
        assertEquals(2025, qRange.filters.yearFilter?.maxYear)
        assertEquals("KR", qRange.filters.country?.isoCode)

        val qLast5 = QueryParser.parse("action movies from past 5 years")
        assertNotNull(qLast5.filters.yearFilter?.minYear)
        assertNotNull(qLast5.filters.yearFilter?.maxYear)

        // 3. Regional / language modifiers must not become fake actor queries
        val southIn = QueryParser.parse("south indian action movies")
        assertEquals("IN", southIn.filters.country?.isoCode)
        assertTrue(GenreDictionary.ACTION.id in southIn.filters.allGenreIds)
        assertNull(southIn.filters.personQuery)

        val enHorror = QueryParser.parse("english horror movies")
        assertEquals("en", enHorror.filters.language?.isoCode)
        assertTrue(GenreDictionary.HORROR.id in enHorror.filters.allGenreIds)
        assertNull(enHorror.filters.personQuery)

        // 4. Title collisions ("Captain America", "World War Z", sequel "Iron Man 2")
        val cap = QueryParser.parse("captain america")
        assertNull("Must not hijack Captain America as US country filter", cap.filters.country)
        assertEquals("Captain America", cap.filters.personQuery)

        val wwz = QueryParser.parse("world war z")
        assertFalse("Must not hijack World War Z as War genre", GenreDictionary.WAR.id in wwz.filters.allGenreIds)
        assertEquals("World War Z", wwz.filters.personQuery)

        val im2 = QueryParser.parse("iron man 2")
        assertEquals("Iron Man 2", im2.filters.personQuery)

        // 5. Person + keyword / mood combinations must preserve person
        val nolanSpace = QueryParser.parse("Christopher Nolan space movies")
        assertEquals("Christopher Nolan", nolanSpace.filters.personQuery)
        assertTrue(nolanSpace.filters.keywords.any { it.canonicalName == "Space" })

        val disturbingCruise = QueryParser.parse("disturbing Tom Cruise movies")
        assertEquals("Tom Cruise", disturbingCruise.filters.personQuery)
        assertEquals("Disturbing & Intense", disturbingCruise.filters.mood?.label)

        // 6. Negations ("without comedy", "not zombie") exclude rather than match positively
        val noZombie = QueryParser.parse("horror movies not zombie")
        assertTrue(GenreDictionary.HORROR.id in noZombie.filters.allGenreIds)
        assertFalse(GenreDictionary.HORROR.id in noZombie.filters.excludedGenreIds)
        assertTrue(noZombie.filters.keywords.none { it.canonicalName == "Zombie" })
        assertTrue(noZombie.filters.excludedKeywords.any { it.canonicalName == "Zombie" })

        val noComedy = QueryParser.parse("action movies without comedy")
        assertTrue(GenreDictionary.ACTION.id in noComedy.filters.allGenreIds)
        assertFalse(GenreDictionary.COMEDY.id in noComedy.filters.allGenreIds)
        assertTrue(GenreDictionary.COMEDY.id in noComedy.filters.excludedGenreIds)

        // 7. Overlapping keyword deduplication ("Underrated psychological thrillers")
        val psy = QueryParser.parse("Underrated psychological thrillers")
        assertEquals(listOf("Psychological Thriller"), psy.filters.keywords.map { it.canonicalName })

        // 8. Pronouns when no person is active do not assume LOAD_MORE
        val danglingPronoun = QueryParser.parse("his movies", hasActiveSessionContext = true, hasActivePerson = false)
        assertFalse(danglingPronoun.intent == QueryIntentType.LOAD_MORE)

        // 9. Garbage, emoji, punctuation-only, and long inputs never throw
        listOf("", "   ", "??!!@@##", "🔥💀🎬", "a ".repeat(250)).forEach { weird ->
            val out = QueryParser.parse(weird)
            assertNotNull(out.intent)
        }
    }

    @Test
    fun `150-suite evaluation fixes - complex sentences, cues, dates, removals, and contradictions`() {
        // Level 1 #15 & Level 2 #18, #22, #24, #25
        assertNull(QueryParser.parse("Recommend family-friendly movies.").filters.personQuery)
        assertNull(QueryParser.parse("Find movies with lots of suspense.").filters.personQuery)
        assertNull(QueryParser.parse("Show me movies with ghosts.").filters.personQuery)
        assertNull(QueryParser.parse("Suggest movies with mind-blowing twists.").filters.personQuery)
        assertNull(QueryParser.parse("Find movies that are really disturbing.").filters.personQuery)

        // Level 4 #47, #48, #49, #54
        assertNull(QueryParser.parse("Show me the oldest movies in my library.").filters.personQuery)
        val fiveYears = QueryParser.parse("Find movies from the last five years.")
        assertNotNull(fiveYears.filters.yearFilter)
        assertNull(fiveYears.filters.personQuery)
        val onwards = QueryParser.parse("Give me comedy movies from 2019 onwards.")
        assertEquals(2019, onwards.filters.yearFilter?.minYear)
        assertNull(onwards.filters.personQuery)
        assertNull(QueryParser.parse("Find the most recent Korean horror movies.").filters.personQuery)

        // Level 5 #60, #66, #67, #68, #69
        val q60 = QueryParser.parse("Find American psychological thrillers with good ratings.")
        assertEquals(SortPreference.TOP_RATED, q60.filters.sortPreference)
        assertNull(q60.filters.personQuery)
        assertNotNull(QueryParser.parse("Find underrated Korean horror movies from the last decade.").filters.yearFilter)
        val q67 = QueryParser.parse("Show me highly rated Japanese animated fantasy movies.")
        assertEquals(SortPreference.TOP_RATED, q67.filters.sortPreference)
        assertNull(q67.filters.personQuery)
        assertNull(QueryParser.parse("Recommend Indian crime thrillers with strong female leads.").filters.personQuery)
        assertNull(QueryParser.parse("Find science fiction movies involving space exploration released after 2015.").filters.personQuery)

        // Level 6 #79 dual-actor
        val q79 = QueryParser.parse("Show me movies starring both Brad Pitt and Leonardo DiCaprio.")
        assertEquals(listOf("Brad Pitt", "Leonardo Dicaprio"), q79.filters.actorQueries)

        // Level 7 & 8 #82, #93, #95, #97, #100
        assertTrue(GenreDictionary.THRILLER.id in QueryParser.parse("Suggest a movie that will keep me on the edge of my seat.").filters.allGenreIds)
        assertNull(QueryParser.parse("scifi movies plz").filters.personQuery)
        assertNull(QueryParser.parse("i want sum scary movis").filters.personQuery)
        val q97 = QueryParser.parse("best psycological thrillers")
        assertNull(q97.filters.personQuery)
        assertTrue(q97.filters.keywords.any { it.canonicalName.contains("Psychological") })
        val q100 = QueryParser.parse("find me mind bendng movies")
        assertNull(q100.filters.personQuery)
        assertEquals("Mind-Bending", q100.filters.mood?.label)

        // Level 9 complex sentences (#101..#110) must never invent fake Title/Person
        listOf(
            "I'm in the mood for some really scary Indonesian films from the last five years.",
            "Can you find me Korean movies that combine crime, mystery and thriller elements?",
            "I want science fiction movies about artificial intelligence, preferably released after 2015.",
            "Show me underrated Japanese horror films that aren't too old.",
            "Find movies similar in genre to Interstellar, but with more mystery.",
            "I want action movies with excellent fight choreography and less comedy.",
            "Recommend psychological thrillers with unexpected endings from any country.",
            "Find supernatural horror movies that are based on folklore.",
            "Show me movies about survival in space with high audience ratings.",
            "Give me some dark fantasy movies with horror elements released between 2010 and 2024."
        ).forEach { complexQuery ->
            val p = QueryParser.parse(complexQuery)
            assertNull("Must not invent fake person for: $complexQuery", p.filters.personQuery)
            assertNull("Must not invent unmatchedPersonHint for: $complexQuery", p.unmatchedPersonHint)
        }
        assertEquals("Interstellar", QueryParser.parse("Find movies similar in genre to Interstellar, but with more mystery.").filters.similarToTitle)
        assertTrue(GenreDictionary.COMEDY.id in QueryParser.parse("I want action movies with excellent fight choreography and less comedy.").filters.excludedGenreIds)

        // Level 10 conversational sequences
        val ctx = ConversationContextManager()
        ctx.applyParsedTurn(QueryParser.parse("Show me Indonesian horror movies.", hasActiveSessionContext = ctx.hasActiveContext))
        val sortThem = QueryParser.parse("Sort them by rating.", hasActiveSessionContext = ctx.hasActiveContext, hasActivePerson = false)
        assertEquals(QueryIntentType.CHANGE_SORT, sortThem.intent)
        assertEquals(SortPreference.TOP_RATED, ctx.applyParsedTurn(sortThem).sortPreference)
        val oldestFirst = QueryParser.parse("Show me the oldest first.", hasActiveSessionContext = ctx.hasActiveContext, hasActivePerson = false)
        assertEquals(QueryIntentType.CHANGE_SORT, oldestFirst.intent)
        assertEquals("ID", ctx.applyParsedTurn(oldestFirst).country?.isoCode)

        val removeCountry = QueryParser.parse("Remove the country filter.", hasActiveSessionContext = ctx.hasActiveContext, hasActivePerson = false)
        assertEquals(QueryIntentType.REMOVE_FILTER, removeCountry.intent)
        assertNull(ctx.applyParsedTurn(removeCountry).country)
        assertEquals(QueryIntentType.RESET, QueryParser.parse("Clear all filters.", hasActiveSessionContext = ctx.hasActiveContext).intent)

        // Level 11, 12, 13, 14
        assertNull(QueryParser.parse("Something like horror.").filters.similarToTitle)
        val q133 = QueryParser.parse("Recommend Korean thrillers but exclude movies before 2015.")
        assertEquals(2015, q133.filters.yearFilter?.minYear)
        assertNull(q133.filters.personQuery)
        val q136 = QueryParser.parse("Show me English-language horror movies that are not American.")
        assertTrue("US" in q136.filters.excludedCountryIsos)
        assertNull(q136.filters.country)
        val q139 = QueryParser.parse("Show me the top 10 highest-rated horror movies.")
        assertEquals(10, q139.filters.resultLimit)
        assertEquals(SortPreference.TOP_RATED, q139.filters.sortPreference)
        val q141 = QueryParser.parse("Show me underrated movies with ratings above 7.")
        assertEquals(7.0, q141.filters.minVoteAverage)
        assertTrue(QueryParser.parse("Find horror movies released after 2020 before 2015.").filters.isContradictoryDateRange)
        assertNotNull(QueryParser.parse("Find a movie with the title \"The\" and show me similar movies.").clarificationPrompt)

        // Ensure "aren't too old" does not trigger additive REFINE_FILTER under active context
        val notTooOld = QueryParser.parse("Show me underrated Japanese horror films that aren't too old.", hasActiveSessionContext = true)
        assertEquals(QueryIntentType.DISCOVER, notTooOld.intent)

        // Ensure watch-history exclusion explains limitation cleanly
        val watchedExcl = QueryParser.parse("Find highly rated thrillers excluding movies I've already watched.")
        assertNotNull(watchedExcl.filters.unsupportedExclusionNote)
    }
}
