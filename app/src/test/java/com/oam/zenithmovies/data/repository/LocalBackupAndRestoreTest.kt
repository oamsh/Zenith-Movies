package com.oam.zenithmovies.data.repository

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalBackupAndRestoreTest {

    @Test
    fun `v2 backup bundle round-trip preserves watch history, server prefs, and all app settings`() {
        val original = UserBackupBundle(
            version = UserBackupBundle.CURRENT_BACKUP_VERSION,
            deviceSyncId = "ZENITH-LOCAL001",
            exportTimestamp = 1765770000000L,
            watchProgressMap = mapOf(
                "movie_550" to WatchProgressItem(
                    tmdbId = 550,
                    title = "Fight Club",
                    posterUrl = "/pB8BM7pdSp6B6Ih7QZ4DrQ3PmJK.jpg",
                    isTv = false,
                    lastPositionMs = 2450_000L,
                    durationMs = 8340_000L,
                    updatedAt = 1765769000000L
                ),
                "tv_1399_s2_e4" to WatchProgressItem(
                    tmdbId = 1399,
                    title = "Game of Thrones",
                    posterUrl = "/u3bZgnGQ9T01sWNhyveQz0wH0Hl.jpg",
                    isTv = true,
                    season = 2,
                    episode = 4,
                    lastPositionMs = 1200_000L,
                    durationMs = 3100_000L,
                    updatedAt = 1765769500000L
                )
            ),
            serverPreferencesMap = mapOf(
                "movie_550" to ServerPreference(
                    mediaKey = "movie_550",
                    serverName = "Pixeldrain 1080p",
                    providerId = "vega",
                    qualityBadge = "1080p",
                    lastUsedAt = 1765769100000L
                )
            ),
            serverReliabilityMap = mapOf(
                "vega_pixeldrain 1080p" to ServerReliability(
                    serverName = "Pixeldrain 1080p",
                    providerId = "vega",
                    successCount = 12,
                    failureCount = 1,
                    lastSuccessAt = 1765769100000L,
                    lastFailureAt = 0L
                )
            ),
            appSettings = BackupAppSettings(
                preferredAudioLanguage = "hi",
                parallelStreamingEnabled = false,
                excludedQualities = listOf("360p", "CAM"),
                disabledProviders = listOf("vidfast"),
                providerOrder = listOf("moviebox", "vega", "hdhub4u"),
                streamingSourceModeId = StreamingSourceMode.OTT_MIRRORS.id,
                autoFallbackToOttMirrors = false,
                catalogProviderId = "moviebox",
                contentRegionCode = "IN",
                dnsProviderId = "adguard",
                otaAutoCheckEnabled = false,
                wifiOnlyDownloads = true,
                haptics = BackupHapticSettings(
                    isEnabled = true,
                    level = "STRONG",
                    duration = "SHORT",
                    navigationHaptics = true,
                    playerHaptics = false,
                    scrollHaptics = true
                ),
                ambientBackdrop = BackupAmbientSettings(
                    enabled = true,
                    styleId = "color_glow",
                    intensityId = "vivid"
                ),
                appearance = BackupAppearanceSettings(
                    immersiveStickyScroll = true,
                    seekbarStyleId = PlayerSeekbarStyle.LIQUID_CAPSULE.id,
                    accentModeId = AppAccentMode.CUSTOM.id,
                    customAccentArgb = 0xFF00E5FF.toInt(),
                    liquidGlassEnabled = false,
                    performanceModeEnabled = true,
                    cinemaFrameRateMatching = false
                ),
                downloadMetadata = mapOf(
                    "dl_1" to """{"downloadId":"dl_1","title":"Inception"}"""
                )
            ),
            metadata = mapOf("appName" to "ZenithMovies", "appVersion" to "1.0.6")
        )

        val json = UserDataSyncManager.serializeBackupBundle(original)
        val parsed = UserDataSyncManager.parseBackupJson(json, fallbackDeviceId = "ZENITH-FALLBACK")

        assertNotNull(parsed)
        assertEquals(2, parsed!!.version)
        assertEquals("ZENITH-LOCAL001", parsed.deviceSyncId)
        assertEquals(2, parsed.watchProgressMap.size)
        assertEquals(2450_000L, parsed.watchProgressMap["movie_550"]?.lastPositionMs)
        assertEquals(2, parsed.watchProgressMap["tv_1399_s2_e4"]?.season)
        assertEquals("Pixeldrain 1080p", parsed.serverPreferencesMap["movie_550"]?.serverName)
        assertEquals(12, parsed.serverReliabilityMap["vega_pixeldrain 1080p"]?.successCount)

        val settings = parsed.appSettings
        assertNotNull(settings)
        assertEquals("hi", settings!!.preferredAudioLanguage)
        assertEquals(false, settings.parallelStreamingEnabled)
        assertEquals(listOf("360p", "CAM"), settings.excludedQualities)
        assertEquals(listOf("vidfast"), settings.disabledProviders)
        assertEquals(listOf("moviebox", "vega", "hdhub4u"), settings.providerOrder)
        assertEquals(StreamingSourceMode.OTT_MIRRORS.id, settings.streamingSourceModeId)
        assertEquals(false, settings.autoFallbackToOttMirrors)
        assertEquals("moviebox", settings.catalogProviderId)
        assertEquals("IN", settings.contentRegionCode)
        assertEquals("adguard", settings.dnsProviderId)
        assertEquals(false, settings.otaAutoCheckEnabled)
        assertEquals(true, settings.wifiOnlyDownloads)
        assertEquals("STRONG", settings.haptics?.level)
        assertEquals(false, settings.haptics?.playerHaptics)
        assertEquals("color_glow", settings.ambientBackdrop?.styleId)
        assertEquals("vivid", settings.ambientBackdrop?.intensityId)
        assertEquals(true, settings.appearance?.immersiveStickyScroll)
        assertEquals(PlayerSeekbarStyle.LIQUID_CAPSULE.id, settings.appearance?.seekbarStyleId)
        assertEquals(AppAccentMode.CUSTOM.id, settings.appearance?.accentModeId)
        assertEquals(0xFF00E5FF.toInt(), settings.appearance?.customAccentArgb)
        assertEquals(false, settings.appearance?.liquidGlassEnabled)
        assertEquals(true, settings.appearance?.performanceModeEnabled)
        assertEquals(false, settings.appearance?.cinemaFrameRateMatching)
        assertEquals("""{"downloadId":"dl_1","title":"Inception"}""", settings.downloadMetadata?.get("dl_1"))
    }

    @Test
    fun `legacy v1 backup bundle parses cleanly with null appSettings`() {
        val legacyJson = """
            {
              "version": 1,
              "deviceSyncId": "ZENITH-OLD",
              "exportTimestamp": 1700000000000,
              "watchProgressMap": {
                "movie_101": {
                  "tmdbId": 101,
                  "title": "Leon",
                  "posterUrl": "/poster.jpg",
                  "isTv": false,
                  "season": 1,
                  "episode": 1,
                  "lastPositionMs": 95000,
                  "durationMs": 6000000,
                  "updatedAt": 1700000000000
                }
              },
              "serverPreferencesMap": {
                "movie_101": {
                  "mediaKey": "movie_101",
                  "serverName": "VMovies Fast",
                  "providerId": "vega",
                  "qualityBadge": "1080p",
                  "lastUsedAt": 1700000000000
                }
              }
            }
        """.trimIndent()

        val parsed = UserDataSyncManager.parseBackupJson(legacyJson)
        assertNotNull(parsed)
        assertEquals(1, parsed!!.version)
        assertEquals(1, parsed.watchProgressMap.size)
        assertEquals("Leon", parsed.watchProgressMap["movie_101"]?.title)
        assertEquals("VMovies Fast", parsed.serverPreferencesMap["movie_101"]?.serverName)
        assertTrue(parsed.serverReliabilityMap.isEmpty())
        assertNull(parsed.appSettings)
    }

    @Test
    fun `raw watch progress backup file converts to UserBackupBundle cleanly`() {
        val rawMapJson = Gson().toJson(
            mapOf(
                "movie_77" to WatchProgressItem(
                    tmdbId = 77,
                    title = "Memento",
                    posterUrl = "/memento.jpg",
                    isTv = false,
                    lastPositionMs = 42_000L,
                    durationMs = 6780_000L
                )
            )
        )

        val parsed = UserDataSyncManager.parseBackupJson(rawMapJson, fallbackDeviceId = "ZENITH-FALLBACK")
        assertNotNull(parsed)
        assertEquals("ZENITH-FALLBACK", parsed!!.deviceSyncId)
        assertEquals(1, parsed.watchProgressMap.size)
        assertEquals("Memento", parsed.watchProgressMap["movie_77"]?.title)
    }

    @Test
    fun `invalid or unrelated json files are rejected safely`() {
        assertNull(UserDataSyncManager.parseBackupJson(""))
        assertNull(UserDataSyncManager.parseBackupJson("   \n  "))
        assertNull(UserDataSyncManager.parseBackupJson("{not valid json"))
        assertNull(UserDataSyncManager.parseBackupJson("""["array","not","backup"]"""))
        assertNull(UserDataSyncManager.parseBackupJson("""{"unrelated":"payload","count":3}"""))
    }

    @Test
    fun `backup filename and byte formatting helpers produce expected strings`() {
        val name = UserDataSyncManager.defaultBackupFileName(1765770000000L)
        assertTrue(name.startsWith("zenith_movies_backup_"))
        assertTrue(name.endsWith(".json"))
        assertFalse(name.contains(" "))

        assertEquals("0 B", UserDataSyncManager.formatBytes(0L))
        assertEquals("512 B", UserDataSyncManager.formatBytes(512L))
        assertEquals("2.0 KB", UserDataSyncManager.formatBytes(2048L))
        assertEquals("1.5 MB", UserDataSyncManager.formatBytes(1572864L))
    }
}
