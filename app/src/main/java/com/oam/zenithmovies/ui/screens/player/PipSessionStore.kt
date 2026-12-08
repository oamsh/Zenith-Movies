package com.oam.zenithmovies.ui.screens.player

import android.content.Context
import android.content.Intent
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType

/**
 * Persists the active playback session across PiP dismissals and OS background process kills
 * so tapping the launcher icon after closing PiP reliably restores the player screen.
 */
object PipSessionStore {
    private const val PREFS_NAME = "zenith_pip_restore_prefs"
    private const val KEY_PENDING_RESTORE = "pending_restore_flag"
    private const val KEY_TIMESTAMP_MS = "pending_restore_ts"
    private const val KEY_TMDB_ID = "tmdb_id"
    private const val KEY_TITLE = "title"
    private const val KEY_IS_TV = "is_tv"
    private const val KEY_SEASON = "season"
    private const val KEY_EPISODE = "episode"
    private const val KEY_POSITION_MS = "position_ms"
    private const val KEY_POSTER_URL = "poster_url"
    private const val KEY_BACKDROP_URL = "backdrop_url"
    private const val KEY_EPISODE_TITLE = "episode_title"
    private const val KEY_TOTAL_EPISODES = "total_episodes"
    private const val KEY_IMDB_ID = "imdb_id"
    private const val KEY_RELEASE_YEAR = "release_year"
    private const val KEY_CLEAN_TITLE = "clean_title"
    private const val KEY_STREAM_URL = "stream_url"
    private const val KEY_STREAM_TITLE = "stream_title"
    private const val KEY_STREAM_SERVER = "stream_server"
    private const val KEY_STREAM_QUALITY = "stream_quality"
    private const val KEY_STREAM_AUDIO = "stream_audio"
    private const val KEY_STREAM_PROVIDER_ID = "stream_provider_id"
    private const val KEY_STREAM_PROVIDER_NAME = "stream_provider_name"
    private const val KEY_STREAM_MEDIA_TYPE = "stream_media_type"
    private const val KEY_STREAM_HEADERS_JSON = "stream_headers_json"

    private const val RESTORE_TTL_MS = 6 * 60 * 60 * 1000L // 6 hours
    private val gson = Gson()

    data class PipRestoreSnapshot(
        val tmdbId: Int,
        val title: String,
        val isTv: Boolean,
        val season: Int,
        val episode: Int,
        val positionMs: Long,
        val posterUrl: String?,
        val backdropUrl: String?,
        val episodeTitle: String?,
        val totalEpisodes: Int,
        val imdbId: String?,
        val releaseYear: String?,
        val cleanTitle: String?,
        val streamUrl: String?,
        val streamTitle: String?,
        val streamServer: String?,
        val streamQuality: String?,
        val streamAudio: String?,
        val streamProviderId: String?,
        val streamProviderName: String?,
        val streamMediaType: String?,
        val streamHeaders: Map<String, String>
    ) {
        fun toPlayerIntent(context: Context): Intent {
            return Intent(context, PlayerActivity::class.java).apply {
                putExtra(PlayerActivity.EXTRA_TMDB_ID, tmdbId)
                putExtra(PlayerActivity.EXTRA_TITLE, title)
                putExtra(PlayerActivity.EXTRA_IS_TV, isTv)
                putExtra(PlayerActivity.EXTRA_SEASON, season)
                putExtra(PlayerActivity.EXTRA_EPISODE, episode)
                putExtra(PlayerActivity.EXTRA_START_POSITION_MS, positionMs)
                if (!posterUrl.isNullOrBlank()) putExtra(PlayerActivity.EXTRA_POSTER_URL, posterUrl)
                if (!backdropUrl.isNullOrBlank()) putExtra(PlayerActivity.EXTRA_BACKDROP_URL, backdropUrl)
                if (!episodeTitle.isNullOrBlank()) putExtra(PlayerActivity.EXTRA_EPISODE_TITLE, episodeTitle)
                putExtra(PlayerActivity.EXTRA_TOTAL_EPISODES, totalEpisodes)
                if (!imdbId.isNullOrBlank()) putExtra(PlayerActivity.EXTRA_IMDB_ID, imdbId)
                if (!releaseYear.isNullOrBlank()) putExtra(PlayerActivity.EXTRA_RELEASE_YEAR, releaseYear)
                if (!cleanTitle.isNullOrBlank()) putExtra(PlayerActivity.EXTRA_CLEAN_TITLE, cleanTitle)
                if (!streamUrl.isNullOrBlank() && !streamUrl.startsWith("dummy://")) {
                    putExtra(PlayerActivity.EXTRA_STREAM_URL, streamUrl)
                    putExtra(PlayerActivity.EXTRA_STREAM_TITLE, streamTitle ?: title)
                    putExtra(PlayerActivity.EXTRA_STREAM_SERVER, streamServer ?: "Selected Release")
                    putExtra(PlayerActivity.EXTRA_STREAM_QUALITY, streamQuality ?: "1080p")
                    putExtra(PlayerActivity.EXTRA_STREAM_AUDIO, streamAudio ?: "Original")
                    putExtra(PlayerActivity.EXTRA_STREAM_PROVIDER_ID, streamProviderId ?: "vegamovies")
                    putExtra(PlayerActivity.EXTRA_STREAM_PROVIDER_NAME, streamProviderName ?: "VegaMovies")
                    putExtra(PlayerActivity.EXTRA_STREAM_MEDIA_TYPE, streamMediaType ?: StreamMediaType.PROGRESSIVE.name)
                    if (streamHeaders.isNotEmpty()) {
                        putExtra(PlayerActivity.EXTRA_STREAM_HEADERS, HashMap(streamHeaders))
                    }
                }
            }
        }
    }

    fun savePendingRestore(
        context: Context,
        snapshot: PipRestoreSnapshot
    ) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean(KEY_PENDING_RESTORE, true)
            .putLong(KEY_TIMESTAMP_MS, System.currentTimeMillis())
            .putInt(KEY_TMDB_ID, snapshot.tmdbId)
            .putString(KEY_TITLE, snapshot.title)
            .putBoolean(KEY_IS_TV, snapshot.isTv)
            .putInt(KEY_SEASON, snapshot.season)
            .putInt(KEY_EPISODE, snapshot.episode)
            .putLong(KEY_POSITION_MS, snapshot.positionMs)
            .putString(KEY_POSTER_URL, snapshot.posterUrl)
            .putString(KEY_BACKDROP_URL, snapshot.backdropUrl)
            .putString(KEY_EPISODE_TITLE, snapshot.episodeTitle)
            .putInt(KEY_TOTAL_EPISODES, snapshot.totalEpisodes)
            .putString(KEY_IMDB_ID, snapshot.imdbId)
            .putString(KEY_RELEASE_YEAR, snapshot.releaseYear)
            .putString(KEY_CLEAN_TITLE, snapshot.cleanTitle)
            .putString(KEY_STREAM_URL, snapshot.streamUrl)
            .putString(KEY_STREAM_TITLE, snapshot.streamTitle)
            .putString(KEY_STREAM_SERVER, snapshot.streamServer)
            .putString(KEY_STREAM_QUALITY, snapshot.streamQuality)
            .putString(KEY_STREAM_AUDIO, snapshot.streamAudio)
            .putString(KEY_STREAM_PROVIDER_ID, snapshot.streamProviderId)
            .putString(KEY_STREAM_PROVIDER_NAME, snapshot.streamProviderName)
            .putString(KEY_STREAM_MEDIA_TYPE, snapshot.streamMediaType)
            .putString(KEY_STREAM_HEADERS_JSON, if (snapshot.streamHeaders.isNotEmpty()) gson.toJson(snapshot.streamHeaders) else null)
            .commit()
    }

    fun hasPendingRestore(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_PENDING_RESTORE, false)) return false
        val age = System.currentTimeMillis() - prefs.getLong(KEY_TIMESTAMP_MS, 0L)
        if (age < 0L || age > RESTORE_TTL_MS) {
            clearPendingRestore(context)
            return false
        }
        return prefs.getInt(KEY_TMDB_ID, -1) != -1
    }

    fun consumePendingRestore(context: Context): PipRestoreSnapshot? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!hasPendingRestore(context)) return null

        val tmdbId = prefs.getInt(KEY_TMDB_ID, -1)
        if (tmdbId == -1) {
            clearPendingRestore(context)
            return null
        }

        val headersJson = prefs.getString(KEY_STREAM_HEADERS_JSON, null)
        val headers: Map<String, String> = if (!headersJson.isNullOrBlank()) {
            runCatching {
                val type = object : TypeToken<Map<String, String>>() {}.type
                gson.fromJson<Map<String, String>>(headersJson, type) ?: emptyMap()
            }.getOrDefault(emptyMap())
        } else emptyMap()

        val snapshot = PipRestoreSnapshot(
            tmdbId = tmdbId,
            title = prefs.getString(KEY_TITLE, "Movie Stream") ?: "Movie Stream",
            isTv = prefs.getBoolean(KEY_IS_TV, false),
            season = prefs.getInt(KEY_SEASON, 1),
            episode = prefs.getInt(KEY_EPISODE, 1),
            positionMs = prefs.getLong(KEY_POSITION_MS, 0L),
            posterUrl = prefs.getString(KEY_POSTER_URL, null),
            backdropUrl = prefs.getString(KEY_BACKDROP_URL, null),
            episodeTitle = prefs.getString(KEY_EPISODE_TITLE, null),
            totalEpisodes = prefs.getInt(KEY_TOTAL_EPISODES, 1),
            imdbId = prefs.getString(KEY_IMDB_ID, null),
            releaseYear = prefs.getString(KEY_RELEASE_YEAR, null),
            cleanTitle = prefs.getString(KEY_CLEAN_TITLE, null),
            streamUrl = prefs.getString(KEY_STREAM_URL, null),
            streamTitle = prefs.getString(KEY_STREAM_TITLE, null),
            streamServer = prefs.getString(KEY_STREAM_SERVER, null),
            streamQuality = prefs.getString(KEY_STREAM_QUALITY, null),
            streamAudio = prefs.getString(KEY_STREAM_AUDIO, null),
            streamProviderId = prefs.getString(KEY_STREAM_PROVIDER_ID, null),
            streamProviderName = prefs.getString(KEY_STREAM_PROVIDER_NAME, null),
            streamMediaType = prefs.getString(KEY_STREAM_MEDIA_TYPE, null),
            streamHeaders = headers
        )
        clearPendingRestore(context)
        return snapshot
    }

    fun clearPendingRestore(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_PENDING_RESTORE, false).apply()
    }
}
