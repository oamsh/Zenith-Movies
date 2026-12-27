package com.oam.zenithmovies.data.repository

import android.content.Context
import android.webkit.WebView
import coil.Coil
import coil.annotation.ExperimentalCoilApi
import com.oam.zenithmovies.streaming.download.InternalStorageHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Keeps Zenith's cache footprint healthy (~100-150 MB max instead of growing toward 1 GB):
 * - Caps WebView's Chromium HTTP cache before WebView initialization (preserving cookies/WAF tokens in app_webview/)
 * - Removes Chromium crash dump bloat
 * - Prunes subtitle, translation, diagnostics, and stale partial OTA caches by age and size cap
 */
object CacheMaintenanceManager {

    const val MAX_WEBVIEW_HTTP_CACHE_BYTES: Long = 40L * 1024L * 1024L // 40 MB
    const val MAX_SUBTITLES_CACHE_BYTES: Long = 15L * 1024L * 1024L   // 15 MB
    const val MAX_TRANSLATED_CACHE_BYTES: Long = 15L * 1024L * 1024L  // 15 MB
    const val MAX_DIAGNOSTICS_CACHE_BYTES: Long = 5L * 1024L * 1024L  // 5 MB

    const val SUBTITLES_MAX_AGE_MS: Long = 7L * 24L * 60L * 60L * 1000L
    const val TRANSLATED_MAX_AGE_MS: Long = 14L * 24L * 60L * 60L * 1000L
    const val DIAGNOSTICS_MAX_AGE_MS: Long = 3L * 24L * 60L * 60L * 1000L
    private const val STALE_OTA_PART_AGE_MS: Long = 24L * 60L * 60L * 1000L

    /**
     * Must run in Application.onCreate() BEFORE CookieManager / WebView touches Chromium's disk cache.
     * Preserves app_webview/ (cookies, localStorage, Cloudflare clearance) untouched.
     */
    fun pruneWebViewStartupCaches(context: Context) {
        pruneWebViewCacheDir(context.cacheDir)
    }

    internal fun pruneWebViewCacheDir(
        cacheDir: File?,
        maxWebViewCacheBytes: Long = MAX_WEBVIEW_HTTP_CACHE_BYTES
    ) {
        if (cacheDir == null || !cacheDir.isDirectory) return

        // Always discard stale native crash dumps inside cacheDir
        listOf(
            File(cacheDir, "Crash Reports"),
            File(cacheDir, "WebView/Crashpad"),
            File(cacheDir, "WebView/Crash Reports")
        ).forEach { dumpDir ->
            if (dumpDir.exists()) runCatching { dumpDir.deleteRecursively() }
        }

        val webViewCacheRoot = File(cacheDir, "WebView")
        if (!webViewCacheRoot.isDirectory) return

        val httpCacheDirs = listOf(
            File(webViewCacheRoot, "Default/HTTP Cache"),
            File(webViewCacheRoot, "Default/Cache"),
            File(webViewCacheRoot, "Default/Code Cache")
        )
        val currentWebViewCacheBytes = InternalStorageHelper.computeDistinctFolderBytes(httpCacheDirs)
        if (currentWebViewCacheBytes > maxWebViewCacheBytes) {
            httpCacheDirs.forEach { dir ->
                if (dir.exists()) runCatching { dir.deleteRecursively() }
            }
        }
    }

    /**
     * Safe background pruning for subtitle, translation, diagnostic, and stale OTA partial caches.
     */
    fun pruneSecondaryCaches(context: Context, nowMs: Long = System.currentTimeMillis()) {
        pruneSecondaryDirs(
            cacheDir = context.cacheDir,
            filesDir = context.filesDir,
            nowMs = nowMs
        )
    }

    internal fun pruneSecondaryDirs(
        cacheDir: File?,
        filesDir: File?,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (cacheDir != null && cacheDir.isDirectory) {
            pruneDirectoryByAgeAndCap(
                dir = File(cacheDir, "subtitles"),
                maxAgeMs = SUBTITLES_MAX_AGE_MS,
                maxBytes = MAX_SUBTITLES_CACHE_BYTES,
                nowMs = nowMs
            )
            pruneDirectoryByAgeAndCap(
                dir = File(cacheDir, "translated_subtitles"),
                maxAgeMs = TRANSLATED_MAX_AGE_MS,
                maxBytes = MAX_TRANSLATED_CACHE_BYTES,
                nowMs = nowMs
            )
            pruneDirectoryByAgeAndCap(
                dir = File(cacheDir, "diagnostics"),
                maxAgeMs = DIAGNOSTICS_MAX_AGE_MS,
                maxBytes = MAX_DIAGNOSTICS_CACHE_BYTES,
                nowMs = nowMs
            )
        }

        if (filesDir != null && filesDir.isDirectory) {
            val otaDir = File(filesDir, "ota_updates")
            if (otaDir.isDirectory) {
                otaDir.listFiles()?.forEach { file ->
                    if (file.isFile &&
                        file.name.endsWith(".apk.part", ignoreCase = true) &&
                        (nowMs - file.lastModified()) > STALE_OTA_PART_AGE_MS
                    ) {
                        runCatching { file.delete() }
                    }
                }
            }
        }
    }

    /**
     * Deletes files older than [maxAgeMs], then evicts oldest remaining files until directory size <= [maxBytes].
     * Returns total bytes freed.
     */
    internal fun pruneDirectoryByAgeAndCap(
        dir: File,
        maxAgeMs: Long,
        maxBytes: Long,
        nowMs: Long = System.currentTimeMillis()
    ): Long {
        if (!dir.exists() || !dir.isDirectory) return 0L
        val allFiles = mutableListOf<File>()
        fun collect(node: File) {
            if (node.isDirectory) {
                node.listFiles()?.forEach { collect(it) }
            } else if (node.isFile) {
                allFiles.add(node)
            }
        }
        collect(dir)
        if (allFiles.isEmpty()) return 0L

        var freed = 0L
        val survivors = mutableListOf<File>()
        for (file in allFiles) {
            val age = (nowMs - file.lastModified()).coerceAtLeast(0L)
            if (maxAgeMs > 0L && age > maxAgeMs) {
                val len = file.length().coerceAtLeast(0L)
                if (runCatching { file.delete() }.getOrDefault(false)) {
                    freed += len
                }
            } else {
                survivors.add(file)
            }
        }

        var remainingBytes = survivors.sumOf { it.length().coerceAtLeast(0L) }
        if (remainingBytes > maxBytes) {
            survivors.sortBy { it.lastModified() }
            for (file in survivors) {
                if (remainingBytes <= maxBytes) break
                val len = file.length().coerceAtLeast(0L)
                if (runCatching { file.delete() }.getOrDefault(false)) {
                    remainingBytes -= len
                    freed += len
                }
            }
        }
        return freed
    }

    fun computeAppCacheSizeBytes(context: Context): Long {
        val dirs = listOfNotNull(
            context.cacheDir,
            context.codeCacheDir,
            context.externalCacheDir
        )
        return InternalStorageHelper.computeDistinctFolderBytes(dirs)
    }

    /**
     * Thorough user-triggered cache cleanup from Settings -> Clear Cache & Temporary Files.
     * Clears Coil disk/memory cache, Chromium WebView HTTP cache, and temporary cache folders
     * without deleting downloaded movies or Cloudflare cookies/app_webview state.
     */
    @OptIn(ExperimentalCoilApi::class)
    suspend fun clearAllCaches(context: Context) {
        withContext(Dispatchers.Main) {
            runCatching {
                val wv = WebView(context)
                wv.clearCache(true)
                wv.clearFormData()
                wv.destroy()
            }
        }
        withContext(Dispatchers.IO) {
            runCatching {
                val loader = Coil.imageLoader(context)
                loader.memoryCache?.clear()
                loader.diskCache?.clear()
            }
            val cacheDir = context.cacheDir
            if (cacheDir != null && cacheDir.isDirectory) {
                cacheDir.listFiles()?.forEach { child ->
                    if (child.name == "WebView") {
                        // Preserve live Chromium WebView container; wipe its disposable crash dumps / temp caches
                        listOf("Crashpad", "Crash Reports").forEach { sub ->
                            runCatching { File(child, sub).deleteRecursively() }
                        }
                    } else {
                        runCatching { child.deleteRecursively() }
                    }
                }
            }
            runCatching { context.codeCacheDir?.deleteRecursively() }
            runCatching { context.externalCacheDir?.deleteRecursively() }
        }
    }
}
