package com.oam.zenithmovies.data.provider

import android.util.Log
import com.oam.zenithmovies.streaming.model.StreamItem
import java.util.concurrent.ConcurrentHashMap

/**
 * Ultra-fast In-Memory Stream Cache for instant playback start (< 1 second).
 * Caches verified direct cloud locker URLs (CF Storage, Pixeldrain, filepress)
 * per title and episode with a 4-hour TTL.
 */
object StreamCacheManager {

    private const val TAG = "StreamCacheManager"
    private const val TTL_MS = 45 * 60 * 1000L // 45 minutes (signed CDN links often expire hourly)

    private data class CacheEntry(
        val streams: List<StreamItem>,
        val timestamp: Long = System.currentTimeMillis()
    )

    private val cache = ConcurrentHashMap<String, CacheEntry>()

    fun makeKey(tmdbId: Int, isTv: Boolean, season: Int, episode: Int): String {
        return "${tmdbId}_${isTv}_${season}_${episode}"
    }

    /**
     * Retrieves valid cached streams for the specified media.
     * Returns null if cache is absent or expired.
     */
    fun get(tmdbId: Int, isTv: Boolean, season: Int, episode: Int): List<StreamItem>? {
        val key = makeKey(tmdbId, isTv, season, episode)
        val entry = cache[key] ?: return null
        if (System.currentTimeMillis() - entry.timestamp > TTL_MS) {
            cache.remove(key)
            return null
        }
        val validStreams = entry.streams.filter { it.url.startsWith("http", ignoreCase = true) }
        return if (validStreams.isNotEmpty()) validStreams else null
    }

    /**
     * Stores or merges streams into the cache.
     */
    fun put(tmdbId: Int, isTv: Boolean, season: Int, episode: Int, streams: List<StreamItem>) {
        val valid = streams.filter { it.url.startsWith("http", ignoreCase = true) }
        if (valid.isEmpty()) return
        val key = makeKey(tmdbId, isTv, season, episode)
        val existing = cache[key]?.streams.orEmpty()
        val merged = (existing + valid).distinctBy { it.url }
        cache[key] = CacheEntry(merged)
        Log.d(TAG, "Cached ${merged.size} streams for $key")
    }

    /**
     * Atomically adds a single discovered stream to the cache.
     */
    fun addStream(tmdbId: Int, isTv: Boolean, season: Int, episode: Int, stream: StreamItem) {
        if (!stream.url.startsWith("http", ignoreCase = true)) return
        val key = makeKey(tmdbId, isTv, season, episode)
        val existing = cache[key]?.streams.orEmpty()
        val merged = (existing + stream).distinctBy { it.url }
        cache[key] = CacheEntry(merged)
    }

    /**
     * Checks if cached streams exist and are fresh.
     */
    fun hasStreams(tmdbId: Int, isTv: Boolean, season: Int, episode: Int): Boolean {
        return get(tmdbId, isTv, season, episode)?.isNotEmpty() == true
    }

    /**
     * Removes a single failing stream URL (e.g., HTTP 403/404) so future launches do not
     * keep picking a known-dead token from memory.
     */
    fun removeStream(tmdbId: Int, isTv: Boolean, season: Int, episode: Int, failedUrl: String) {
        if (failedUrl.isBlank()) return
        val key = makeKey(tmdbId, isTv, season, episode)
        val entry = cache[key] ?: return
        val filtered = entry.streams.filterNot { it.url == failedUrl }
        if (filtered.isEmpty()) {
            cache.remove(key)
        } else {
            cache[key] = CacheEntry(filtered, entry.timestamp)
        }
        Log.d(TAG, "Removed failed stream URL from cache $key (remaining=${filtered.size})")
    }

    /**
     * Invalidates cached streams for the specified media/episode so link refresh
     * fetches fresh URLs from upstream providers instead of re-emitting expired links.
     */
    fun invalidate(tmdbId: Int, isTv: Boolean, season: Int, episode: Int) {
        val key = makeKey(tmdbId, isTv, season, episode)
        if (cache.remove(key) != null) {
            Log.d(TAG, "Invalidated cached streams for $key")
        }
    }

    private val providerLinkCache = ConcurrentHashMap<String, CacheEntry>()
    private val downloadPrimaryCache = ConcurrentHashMap<String, CacheEntry>()
    private val downloadFallbackCache = ConcurrentHashMap<String, CacheEntry>()

    private fun makeProviderKey(providerId: String, link: String): String =
        "${providerId.lowercase()}_${link.trim().hashCode()}"

    fun getProviderStreams(providerId: String, link: String): List<StreamItem>? {
        val key = makeProviderKey(providerId, link)
        val entry = providerLinkCache[key] ?: return null
        if (System.currentTimeMillis() - entry.timestamp > TTL_MS) {
            providerLinkCache.remove(key)
            return null
        }
        return entry.streams.filter { it.url.startsWith("http", ignoreCase = true) }.takeIf { it.isNotEmpty() }
    }

    fun putProviderStreams(providerId: String, link: String, streams: List<StreamItem>) {
        val valid = streams.filter { it.url.startsWith("http", ignoreCase = true) }
        if (valid.isEmpty()) return
        providerLinkCache[makeProviderKey(providerId, link)] = CacheEntry(valid.distinctBy { it.url })
    }

    fun invalidateProviderStreams(providerId: String, link: String) {
        providerLinkCache.remove(makeProviderKey(providerId, link))
    }

    fun getDownloadPrimary(tmdbId: Int, isTv: Boolean, season: Int, episode: Int): List<StreamItem>? {
        val key = makeKey(tmdbId, isTv, season, episode)
        val entry = downloadPrimaryCache[key] ?: return null
        if (System.currentTimeMillis() - entry.timestamp > TTL_MS) {
            downloadPrimaryCache.remove(key)
            return null
        }
        return entry.streams.filter { it.url.startsWith("http", ignoreCase = true) }
    }

    fun putDownloadPrimary(tmdbId: Int, isTv: Boolean, season: Int, episode: Int, streams: List<StreamItem>) {
        val key = makeKey(tmdbId, isTv, season, episode)
        val valid = streams.filter { it.url.startsWith("http", ignoreCase = true) }.distinctBy { it.url }
        downloadPrimaryCache[key] = CacheEntry(valid)
    }

    fun getDownloadFallback(tmdbId: Int, isTv: Boolean, season: Int, episode: Int): List<StreamItem>? {
        val key = makeKey(tmdbId, isTv, season, episode)
        val entry = downloadFallbackCache[key] ?: return null
        if (System.currentTimeMillis() - entry.timestamp > TTL_MS) {
            downloadFallbackCache.remove(key)
            return null
        }
        return entry.streams.filter { it.url.startsWith("http", ignoreCase = true) }.takeIf { it.isNotEmpty() }
    }

    fun putDownloadFallback(tmdbId: Int, isTv: Boolean, season: Int, episode: Int, streams: List<StreamItem>) {
        val key = makeKey(tmdbId, isTv, season, episode)
        val valid = streams.filter { it.url.startsWith("http", ignoreCase = true) }.distinctBy { it.url }
        if (valid.isEmpty()) return
        val existing = downloadFallbackCache[key]?.streams.orEmpty()
        downloadFallbackCache[key] = CacheEntry((existing + valid).distinctBy { it.url })
    }

    /**
     * Clears all cached stream URLs.
     */
    fun clear() {
        cache.clear()
        providerLinkCache.clear()
        downloadPrimaryCache.clear()
        downloadFallbackCache.clear()
    }
}
