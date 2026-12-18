package com.oam.zenithmovies.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class WatchProgressRepositoryTest {

    @Test
    fun ottWatchProgressItems_generateUniqueNonCollidingKeysAndFilterByCatalogMode() {
        val tmdbMovie = WatchProgressItem(
            tmdbId = 550,
            title = "Fight Club",
            isTv = false,
            lastPositionMs = 120_000L,
            durationMs = 7_200_000L
        )
        val ottNetflixMovie1 = WatchProgressItem(
            tmdbId = -1,
            title = "Jolly LLB 3",
            isTv = false,
            lastPositionMs = 90_000L,
            durationMs = 6_000_000L,
            providerId = "netflixMirror",
            providerStreamLink = "nf_post_101",
            providerPostLink = "nf_post_101",
            providerStreamType = "movie"
        )
        val ottNetflixMovie2 = WatchProgressItem(
            tmdbId = -1,
            title = "Dhamaal 4",
            isTv = false,
            lastPositionMs = 60_000L,
            durationMs = 5_400_000L,
            providerId = "netflixMirror",
            providerStreamLink = "nf_post_202",
            providerPostLink = "nf_post_202",
            providerStreamType = "movie"
        )
        val ottPrimeEp1 = WatchProgressItem(
            tmdbId = -1,
            title = "Panchayat",
            isTv = true,
            season = 1,
            episode = 1,
            episodeTitle = "Episode 1",
            lastPositionMs = 180_000L,
            durationMs = 2_100_000L,
            providerId = "primeMirror",
            providerStreamLink = "pv_ep_1",
            providerPostLink = "pv_series_99",
            providerStreamType = "series",
            totalEpisodes = 8
        )
        val ottPrimeEp2 = ottPrimeEp1.copy(
            episode = 2,
            episodeTitle = "Episode 2",
            providerStreamLink = "pv_ep_2"
        )

        val keys = setOf(
            WatchProgressRepository.itemStorageKey(tmdbMovie),
            WatchProgressRepository.itemStorageKey(ottNetflixMovie1),
            WatchProgressRepository.itemStorageKey(ottNetflixMovie2),
            WatchProgressRepository.itemStorageKey(ottPrimeEp1),
            WatchProgressRepository.itemStorageKey(ottPrimeEp2)
        )
        assertEquals("Every distinct Default and OTT item/episode must produce a unique storage key", 5, keys.size)
        assertNotEquals(
            WatchProgressRepository.itemStorageKey(ottNetflixMovie1),
            WatchProgressRepository.itemStorageKey(ottNetflixMovie2)
        )

        val allItems = listOf(tmdbMovie, ottNetflixMovie1, ottNetflixMovie2, ottPrimeEp1, ottPrimeEp2)

        val defaultFiltered = WatchProgressRepository.filterForCatalogMode(
            items = allItems,
            activeCatalogProviderId = CatalogProviderManager.ALL_DEFAULT
        )
        assertEquals(listOf(tmdbMovie), defaultFiltered)

        val ottCombinedFiltered = WatchProgressRepository.filterForCatalogMode(
            items = allItems,
            activeCatalogProviderId = CatalogProviderManager.OTT_COMBINED
        )
        assertEquals(listOf(ottNetflixMovie1, ottNetflixMovie2, ottPrimeEp1, ottPrimeEp2), ottCombinedFiltered)

        val ottPrimeChipFiltered = WatchProgressRepository.filterForCatalogMode(
            items = allItems,
            activeCatalogProviderId = CatalogProviderManager.OTT_COMBINED,
            selectedOttPlatformId = "primeMirror"
        )
        assertEquals(listOf(ottPrimeEp1, ottPrimeEp2), ottPrimeChipFiltered)

        val singleProviderFiltered = WatchProgressRepository.filterForCatalogMode(
            items = allItems,
            activeCatalogProviderId = "netflixMirror"
        )
        assertEquals(listOf(ottNetflixMovie1, ottNetflixMovie2), singleProviderFiltered)
    }
}
