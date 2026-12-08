package com.oam.zenithmovies.streaming.download

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

data class DownloadMetadata(
    val downloadId: String,
    val title: String,
    val quality: String,
    val audioInfo: String,
    val sizeText: String,
    val fileFormat: String = "MP4",
    val timestamp: Long = System.currentTimeMillis()
)

/**
 * Lightweight, persistent manager for download metadata,
 * preserving multi-language audio tags, quality levels, and file descriptions
 * across app launches and download life-cycles.
 */
object DownloadMetadataManager {
    private const val PREFS_NAME = "zenith_downloads_metadata"

    private fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun saveMetadata(
        context: Context,
        downloadId: String,
        title: String,
        quality: String,
        audioInfo: String,
        sizeText: String,
        fileFormat: String = "MP4"
    ) {
        val json = JSONObject().apply {
            put("downloadId", downloadId)
            put("title", title)
            put("quality", quality)
            put("audioInfo", audioInfo)
            put("sizeText", sizeText)
            put("fileFormat", fileFormat)
            put("timestamp", System.currentTimeMillis())
        }
        getPrefs(context).edit().putString(downloadId, json.toString()).apply()
    }

    fun getMetadata(context: Context, downloadId: String): DownloadMetadata? {
        val raw = getPrefs(context).getString(downloadId, null) ?: return null
        return parseMetadata(raw)
    }

    fun findMetadataForFile(context: Context, fileNameWithoutExt: String): DownloadMetadata? {
        val all = getPrefs(context).all
        val targetName = fileNameWithoutExt.replace("_", " ").lowercase()
        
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
        getPrefs(context).edit().remove(downloadId).apply()
    }

    private fun parseMetadata(jsonStr: String): DownloadMetadata? {
        return runCatching {
            val json = JSONObject(jsonStr)
            DownloadMetadata(
                downloadId = json.optString("downloadId"),
                title = json.optString("title"),
                quality = json.optString("quality"),
                audioInfo = json.optString("audioInfo"),
                sizeText = json.optString("sizeText"),
                fileFormat = json.optString("fileFormat", "MP4"),
                timestamp = json.optLong("timestamp")
            )
        }.getOrNull()
    }
}
