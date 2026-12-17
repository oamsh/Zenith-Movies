package com.oam.zenithmovies.streaming.download

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject
import java.io.File

data class DownloadMetadata(
    val downloadId: String,
    val title: String,
    val quality: String,
    val audioInfo: String,
    val sizeText: String,
    val fileFormat: String = "MP4",
    val mediaType: String = "movie",
    val subtitlePath: String = "",
    val subtitleLabel: String = "",
    val filePath: String = "",
    val timestamp: Long = System.currentTimeMillis()
)

/**
 * Persistent metadata registry for downloads, tracking quality, audio tracks,
 * media type (movie vs tv), output path, and bundled offline subtitles.
 */
object DownloadMetadataManager {
    private const val PREFS_NAME = "zenith_downloads_metadata"

    private fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun inferMediaType(title: String, explicitMediaType: String? = null): String {
        if (!explicitMediaType.isNullOrBlank()) {
            return if (explicitMediaType.equals("tv", true) || explicitMediaType.equals("series", true)) {
                "tv"
            } else {
                "movie"
            }
        }
        val seriesRegex = Regex("""\(S\d+:E\d+\)|\bS\d{1,2}E\d{1,2}\b|\bSeason\s+\d+\b|\bEpisode\s+\d+\b""", RegexOption.IGNORE_CASE)
        return if (seriesRegex.containsMatchIn(title)) "tv" else "movie"
    }

    fun saveMetadata(
        context: Context,
        downloadId: String,
        title: String,
        quality: String,
        audioInfo: String,
        sizeText: String,
        fileFormat: String = "MP4",
        mediaType: String = inferMediaType(title),
        subtitlePath: String = "",
        subtitleLabel: String = "",
        filePath: String = ""
    ) {
        val existing = getMetadata(context, downloadId)
        val json = JSONObject().apply {
            put("downloadId", downloadId)
            put("title", title)
            put("quality", quality)
            put("audioInfo", audioInfo)
            put("sizeText", sizeText)
            put("fileFormat", fileFormat)
            put("mediaType", mediaType)
            put("subtitlePath", subtitlePath.ifBlank { existing?.subtitlePath.orEmpty() })
            put("subtitleLabel", subtitleLabel.ifBlank { existing?.subtitleLabel.orEmpty() })
            put("filePath", filePath.ifBlank { existing?.filePath.orEmpty() })
            put("timestamp", System.currentTimeMillis())
        }
        getPrefs(context).edit().putString(downloadId, json.toString()).apply()
    }

    fun getMetadata(context: Context, downloadId: String): DownloadMetadata? {
        val raw = getPrefs(context).getString(downloadId, null) ?: return null
        return parseMetadata(raw)
    }

    fun getAllMetadata(context: Context): List<DownloadMetadata> {
        return getPrefs(context).all.values.mapNotNull { value ->
            val raw = value as? String ?: return@mapNotNull null
            parseMetadata(raw)
        }.sortedByDescending { it.timestamp }
    }

    fun findMetadataForFile(context: Context, fileNameWithoutExt: String, filePath: String? = null): DownloadMetadata? {
        val all = getPrefs(context).all
        val targetName = fileNameWithoutExt.replace("_", " ").lowercase()

        for ((_, value) in all) {
            val raw = value as? String ?: continue
            val meta = parseMetadata(raw) ?: continue
            if (!filePath.isNullOrBlank() && meta.filePath == filePath) {
                return meta
            }
        }

        for ((key, value) in all) {
            val raw = value as? String ?: continue
            val meta = parseMetadata(raw) ?: continue
            val cleanKey = key.replace("_", " ").lowercase()
            val cleanTitle = meta.title.lowercase()

            if (cleanKey in targetName || targetName in cleanKey || cleanTitle in targetName) {
                return meta
            }
        }
        return null
    }

    fun removeMetadata(context: Context, downloadId: String) {
        val meta = getMetadata(context, downloadId)
        if (meta != null && meta.subtitlePath.isNotBlank()) {
            runCatching { File(meta.subtitlePath).delete() }
        }
        getPrefs(context).edit().remove(downloadId).apply()
    }

    fun removeMetadataForFile(context: Context, filePath: String, fileNameWithoutExt: String) {
        val meta = findMetadataForFile(context, fileNameWithoutExt, filePath) ?: return
        removeMetadata(context, meta.downloadId)
    }

    private fun parseMetadata(jsonStr: String): DownloadMetadata? {
        return runCatching {
            val json = JSONObject(jsonStr)
            val title = json.optString("title")
            DownloadMetadata(
                downloadId = json.optString("downloadId"),
                title = title,
                quality = json.optString("quality"),
                audioInfo = json.optString("audioInfo"),
                sizeText = json.optString("sizeText"),
                fileFormat = json.optString("fileFormat", "MP4"),
                mediaType = inferMediaType(title, json.optString("mediaType").takeIf { it.isNotBlank() }),
                subtitlePath = json.optString("subtitlePath"),
                subtitleLabel = json.optString("subtitleLabel"),
                filePath = json.optString("filePath"),
                timestamp = json.optLong("timestamp")
            )
        }.getOrNull()
    }
}
