package com.oam.zenithmovies.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CacheMaintenanceManagerTest {

    @Test
    fun `pruneWebViewCacheDir removes crash dumps always and HTTP Cache only when over cap`() {
        val root = Files.createTempDirectory("zenith_wv_cache_test").toFile()
        try {
            val crashReports = File(root, "Crash Reports").apply { mkdirs() }
            File(crashReports, "dump.dmp").writeBytes(ByteArray(512))
            val crashpad = File(root, "WebView/Crashpad").apply { mkdirs() }
            File(crashpad, "pad.bin").writeBytes(ByteArray(512))

            val httpCache = File(root, "WebView/Default/HTTP Cache").apply { mkdirs() }
            File(httpCache, "entry1").writeBytes(ByteArray(1024))

            val imageCache = File(root, "image_cache").apply { mkdirs() }
            val imageFile = File(imageCache, "poster.bin").apply { writeBytes(ByteArray(1024)) }

            // Under cap (2048 bytes cap, 1024 bytes HTTP Cache): keep HTTP Cache, delete crash dumps, preserve imageCache
            CacheMaintenanceManager.pruneWebViewCacheDir(root, maxWebViewCacheBytes = 2048L)
            assertFalse(crashReports.exists())
            assertFalse(crashpad.exists())
            assertTrue(httpCache.exists())
            assertTrue(imageFile.exists())

            // Exceed cap: HTTP Cache deleted while image_cache remains intact
            File(httpCache, "entry2").writeBytes(ByteArray(2048))
            CacheMaintenanceManager.pruneWebViewCacheDir(root, maxWebViewCacheBytes = 2048L)
            assertFalse(httpCache.exists())
            assertTrue(imageFile.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `pruneDirectoryByAgeAndCap deletes expired files first then evicts oldest to cap`() {
        val dir = Files.createTempDirectory("zenith_lru_prune_test").toFile()
        try {
            val now = 1_000_000_000L
            val expired = File(dir, "expired.srt").apply {
                writeBytes(ByteArray(500))
                setLastModified(now - 10_000L)
            }
            val oldRecent = File(dir, "old_recent.srt").apply {
                writeBytes(ByteArray(700))
                setLastModified(now - 2_000L)
            }
            val newest = File(dir, "newest.srt").apply {
                writeBytes(ByteArray(600))
                setLastModified(now - 500L)
            }

            val freed = CacheMaintenanceManager.pruneDirectoryByAgeAndCap(
                dir = dir,
                maxAgeMs = 5_000L,
                maxBytes = 800L,
                nowMs = now
            )

            assertFalse(expired.exists())
            assertFalse(oldRecent.exists()) // Evicted by LRU because 700 + 600 > 800
            assertTrue(newest.exists())
            assertEquals(1200L, freed)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `pruneSecondaryDirs cleans stale apk part files while preserving verified apks`() {
        val tempRoot = Files.createTempDirectory("zenith_secondary_prune_test").toFile()
        try {
            val cacheDir = File(tempRoot, "cache").apply { mkdirs() }
            val filesDir = File(tempRoot, "files").apply { mkdirs() }
            val otaDir = File(filesDir, "ota_updates").apply { mkdirs() }
            val now = 5_000_000_000L

            val stalePart = File(otaDir, "ZenithMovies-v10.apk.part").apply {
                writeBytes(ByteArray(1024))
                setLastModified(now - 2L * 24 * 60 * 60 * 1000L)
            }
            val freshPart = File(otaDir, "ZenithMovies-v11.apk.part").apply {
                writeBytes(ByteArray(1024))
                setLastModified(now - 60_000L)
            }
            val completeApk = File(otaDir, "ZenithMovies-v11.apk").apply {
                writeBytes(ByteArray(1024))
                setLastModified(now - 5L * 24 * 60 * 60 * 1000L)
            }

            CacheMaintenanceManager.pruneSecondaryDirs(cacheDir, filesDir, nowMs = now)

            assertFalse(stalePart.exists())
            assertTrue(freshPart.exists())
            assertTrue(completeApk.exists())
        } finally {
            tempRoot.deleteRecursively()
        }
    }
}
