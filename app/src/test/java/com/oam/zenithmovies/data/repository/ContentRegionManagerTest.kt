package com.oam.zenithmovies.data.repository

import com.oam.zenithmovies.data.api.MovieDto
import com.oam.zenithmovies.data.api.TvDto
import com.oam.zenithmovies.data.api.toHomeMediaItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentRegionManagerTest {

    private data class MockMedia(val id: Int, val origin: String)

    private fun regionalPool(count: Int, startId: Int = 100): List<MockMedia> =
        (0 until count).map { MockMedia(startId + it, "REGIONAL") }

    private fun globalPool(count: Int, startId: Int = 1000): List<MockMedia> =
        (0 until count).map { MockMedia(startId + it, "GLOBAL") }

    @Test
    fun blendMaintainsExact70To30RatioAcrossShelfSizes() {
        val regional = regionalPool(60)
        val global = globalPool(60)

        for (target in listOf(10, 20, 30, 50)) {
            val blended = ContentRegionManager.blendRegionalAndGlobal(
                regionalItems = regional,
                globalItems = global,
                targetCount = target,
                isRegionalMode = true,
                idSelector = { it.id }
            )
            assertEquals("Total size mismatch for target=$target", target, blended.size)
            val regionalCount = blended.count { it.origin == "REGIONAL" }
            val globalCount = blended.count { it.origin == "GLOBAL" }
            val expectedRegional = kotlin.math.round(target * 0.70).toInt()
            assertEquals("Regional quota mismatch for target=$target", expectedRegional, regionalCount)
            assertEquals("Global quota mismatch for target=$target", target - expectedRegional, globalCount)
            assertEquals("Must have zero duplicates", target, blended.map { it.id }.toSet().size)
        }
    }

    @Test
    fun blendInterleavesFirstTenItemsInSmoothCadence() {
        val blended = ContentRegionManager.blendRegionalAndGlobal(
            regionalItems = regionalPool(10),
            globalItems = globalPool(10),
            targetCount = 10,
            isRegionalMode = true,
            idSelector = { it.id }
        )

        val origins = blended.map { if (it.origin == "REGIONAL") "R" else "G" }
        assertEquals(listOf("R", "R", "G", "R", "R", "G", "R", "R", "R", "G"), origins)
    }

    @Test
    fun blendDeduplicatesCrossPoolHitsAndPreserves70To30Count() {
        // IDs 100..102 appear in BOTH regional and global lists
        val sharedHits = listOf(MockMedia(100, "REGIONAL"), MockMedia(101, "REGIONAL"), MockMedia(102, "REGIONAL"))
        val regional = sharedHits + (103..120).map { MockMedia(it, "REGIONAL") }
        val global = listOf(MockMedia(100, "GLOBAL"), MockMedia(101, "GLOBAL")) +
            (1000..1020).map { MockMedia(it, "GLOBAL") }

        val blended = ContentRegionManager.blendRegionalAndGlobal(
            regionalItems = regional,
            globalItems = global,
            targetCount = 20,
            isRegionalMode = true,
            idSelector = { it.id }
        )

        assertEquals(20, blended.size)
        assertEquals(20, blended.map { it.id }.toSet().size)
        assertEquals(14, blended.count { it.origin == "REGIONAL" })
        assertEquals(6, blended.count { it.origin == "GLOBAL" })
    }

    @Test
    fun blendBackfillsFromGlobalWhenRegionalPoolIsSparse() {
        val blended = ContentRegionManager.blendRegionalAndGlobal(
            regionalItems = regionalPool(4),
            globalItems = globalPool(25),
            targetCount = 20,
            isRegionalMode = true,
            idSelector = { it.id }
        )

        assertEquals(20, blended.size)
        assertEquals(4, blended.count { it.origin == "REGIONAL" })
        assertEquals(16, blended.count { it.origin == "GLOBAL" })
    }

    @Test
    fun globalModeReturnsUnfilteredGlobalItemsOnly() {
        val blended = ContentRegionManager.blendRegionalAndGlobal(
            regionalItems = regionalPool(10),
            globalItems = globalPool(15),
            targetCount = 10,
            isRegionalMode = false,
            idSelector = { it.id }
        )

        assertEquals(10, blended.size)
        assertTrue(blended.all { it.origin == "GLOBAL" })
    }

    @Test
    fun parsesCloudflareTraceAndCountryIsResponsesSafely() {
        val cfBody = """
            fl=21f102
            h=1.1.1.1
            ip=49.36.120.10
            ts=1730000000.0
            visit_scheme=https
            loc=IN
            tls=TLSv1.3
        """.trimIndent()
        assertEquals("IN", ContentRegionManager.parseCloudflareTraceCountry(cfBody))

        assertNull(ContentRegionManager.parseCloudflareTraceCountry("loc=XX\nip=1.2.3.4"))
        assertNull(ContentRegionManager.parseCloudflareTraceCountry("loc=T1"))
        assertNull(ContentRegionManager.parseCloudflareTraceCountry(""))

        assertEquals("KR", ContentRegionManager.parseCountryIsJson("""{"ip":"1.2.3.4","country":"kr"}"""))
        assertNull(ContentRegionManager.parseCountryIsJson("""{"error":"rate limited"}"""))
        assertNull(ContentRegionManager.parseCountryIsJson("not json"))
    }

    @Test
    fun fallbackResolvesIndiaEvenWithEnUsLocaleTrap() {
        val now = 1_765_000_000_000L
        val freshTime = now - 60_000L
        val staleTime = now - ContentRegionManager.CACHE_TTL_MS - 1_000L

        // 1. Fresh IP cache wins immediately
        assertEquals(
            "AE",
            ContentRegionManager.resolveOfflineFallbackIso(
                cachedIso = "AE",
                cachedAtMs = freshTime,
                nowMs = now,
                telephonyNetworkIso = "us",
                telephonySimIso = "us",
                timeZoneId = "America/New_York",
                localeCountry = "US"
            )
        )

        // 2. Stale IP cache falls back to Telephony before US locale
        assertEquals(
            "IN",
            ContentRegionManager.resolveOfflineFallbackIso(
                cachedIso = "GB",
                cachedAtMs = staleTime,
                nowMs = now,
                telephonyNetworkIso = "in",
                telephonySimIso = "in",
                timeZoneId = "Asia/Kolkata",
                localeCountry = "US"
            )
        )

        // 3. Wi-Fi tablet without SIM falls back to Asia/Kolkata timezone -> IN instead of en_US locale trap
        assertEquals(
            "IN",
            ContentRegionManager.resolveOfflineFallbackIso(
                cachedIso = null,
                cachedAtMs = 0L,
                nowMs = now,
                telephonyNetworkIso = "",
                telephonySimIso = null,
                timeZoneId = "Asia/Kolkata",
                localeCountry = "US"
            )
        )
    }

    @Test
    fun feedCacheKeysIsolateRegionsCleanly() {
        assertEquals("home_feed_IN.json", FeedCacheManager.homeFeedFileName("in"))
        assertEquals("tv_feed_GLOBAL.json", FeedCacheManager.tvFeedFileName("global"))
        assertEquals("KR_28_2", FeedCacheManager.pagedCacheKey("kr", 28, 2))
        assertEquals("GLOBAL", FeedCacheManager.sanitizeRegionKey("  "))

        val cutoff = ContentRegionManager.recentDateCutoff(monthsAgo = 12, nowMs = 1_765_000_000_000L)
        assertTrue(Regex("""\d{4}-\d{2}-\d{2}""").matches(cutoff))
    }

    @Test
    fun mixedShelfMaintains50To50MovieTvAnd70To30RegionalGlobal() {
        val regMovies = (1..30).map {
            MovieDto(it, "RegMovie $it", null, "/p$it.jpg", "/b$it.jpg", "2026-01-01", 8.0, 100)
                .toHomeMediaItem()
        }
        val globMovies = (101..130).map {
            MovieDto(it, "GlobMovie $it", null, "/p$it.jpg", "/b$it.jpg", "2026-01-01", 8.0, 100)
                .toHomeMediaItem()
        }
        val regTv = (1..30).map {
            TvDto(it, "RegTV $it", null, "/tp$it.jpg", "/tb$it.jpg", "2026-01-01", 8.5, 80)
                .toHomeMediaItem()
        }
        val globTv = (101..130).map {
            TvDto(it, "GlobTV $it", null, "/tp$it.jpg", "/tb$it.jpg", "2026-01-01", 8.5, 80)
                .toHomeMediaItem()
        }

        val blendedMovies = ContentRegionManager.blendRegionalAndGlobal(
            regionalItems = regMovies,
            globalItems = globMovies,
            targetCount = 60,
            isRegionalMode = true,
            idSelector = { it.id }
        )
        val blendedTv = ContentRegionManager.blendRegionalAndGlobal(
            regionalItems = regTv,
            globalItems = globTv,
            targetCount = 60,
            isRegionalMode = true,
            idSelector = { it.id }
        )

        val mixed60 = ContentRegionManager.blendMoviesAndTvFiftyFifty(
            movies = blendedMovies,
            tvShows = blendedTv,
            targetCount = 60,
            keySelector = { it.uniqueKey }
        )

        assertEquals(60, mixed60.size)
        // Even with identical numeric TMDB IDs (1..30), uniqueKey separates mv_X and tv_X
        assertEquals(60, mixed60.map { it.uniqueKey }.toSet().size)
        assertEquals(30, mixed60.count { !it.isTv })
        assertEquals(30, mixed60.count { it.isTv })

        // First two positions start with Regional #1 Movie and Regional #1 TV
        assertEquals("RegMovie 1", mixed60[0].title)
        assertEquals("RegTV 1", mixed60[1].title)

        // Exact 70% regional / 30% global across combined shelf (42 Regional + 18 Global)
        assertEquals(42, mixed60.count { it.title.startsWith("Reg") })
        assertEquals(18, mixed60.count { it.title.startsWith("Glob") })
    }

    @Test
    fun mixedShelfBackfillsCleanlyWhenTvPoolIsSmallAndMapsGenres() {
        val movies = (1..40).map {
            MovieDto(it, "M$it", null, "/p.jpg", null, "2026-01-01", 7.0, 50).toHomeMediaItem()
        }
        val sparseTv = (1..6).map {
            TvDto(it, "T$it", null, "/p.jpg", null, "2026-01-01", 7.5, 20).toHomeMediaItem()
        }

        val mixed = ContentRegionManager.blendMoviesAndTvFiftyFifty(
            movies = movies,
            tvShows = sparseTv,
            targetCount = 30,
            keySelector = { it.uniqueKey }
        )
        assertEquals(30, mixed.size)
        assertEquals(6, mixed.count { it.isTv })
        assertEquals(24, mixed.count { !it.isTv })

        assertEquals(10759 to 1, MovieRepository.tvGenreMappingForHome(28))
        assertEquals(10765 to 1, MovieRepository.tvGenreMappingForHome(878))
        assertEquals(80 to 1, MovieRepository.tvGenreMappingForHome(53))
        assertEquals(10759 to 2, MovieRepository.tvGenreMappingForHome(12))
    }
}
