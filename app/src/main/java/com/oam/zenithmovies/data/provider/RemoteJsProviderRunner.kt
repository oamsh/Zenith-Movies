package com.oam.zenithmovies.data.provider

import android.util.Log
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.oam.zenithmovies.data.provider.vega.VegaProviderSandbox
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import com.oam.zenithmovies.streaming.model.SubtitleItem
import com.oam.zenithmovies.streaming.model.SubtitleSource
import com.oam.zenithmovies.streaming.player.AudioLanguageDetector

/**
 * Executes verified remote JS extractor overrides (`extract.js` exporting `extractStreams`)
 * inside [VegaProviderSandbox] for any built-in [providerId].
 *
 * Returns `null` when no verified remote override exists or if the remote script errors out,
 * allowing callers ([MultiProviderResolver], [ProviderHealthInspector]) to safely fall back to
 * the built-in Kotlin provider implementation.
 */
object RemoteJsProviderRunner {

    private const val TAG = "RemoteJsProviderRunner"
    internal const val EXTRACT_MODULE_NAME = "extract"
    internal const val EXTRACT_EXPORT_NAME = "extractStreams"

    @Volatile
    internal var invokeOverrideForTest: (suspend (providerId: String, args: Map<String, Any?>) -> JsonElement?)? = null

    internal fun resetForTest() {
        invokeOverrideForTest = null
    }

    fun hasExtractOverride(providerId: String): Boolean {
        val normalized = providerId.trim().lowercase()
        if (normalized.isBlank()) return false
        return RemoteProviderSyncManager.hasOverrideModule(normalized, EXTRACT_MODULE_NAME)
    }

    /**
     * Runs the verified remote `extract.js` override for [providerId] when installed.
     *
     * @return Parsed [StreamItem] list if the remote script succeeded (which may be empty if the
     *         remote extractor legitimately returned 0 streams), or `null` if no override is
     *         installed or execution threw an error (signaling safe fallback to Kotlin).
     */
    suspend fun extractStreamsOrNull(
        providerId: String,
        tmdbId: Int,
        imdbId: String?,
        title: String,
        year: String?,
        isTv: Boolean,
        season: Int,
        episode: Int,
        onStreamFound: (StreamItem) -> Unit
    ): List<StreamItem>? {
        val normalized = providerId.trim().lowercase()
        if (!hasExtractOverride(normalized)) return null

        val baseUrl = resolveBaseUrlForProvider(normalized)
        val args = linkedMapOf<String, Any?>(
            "providerId" to normalized,
            "tmdbId" to tmdbId,
            "imdbId" to imdbId.orEmpty(),
            "title" to title,
            "year" to year.orEmpty(),
            "isTv" to isTv,
            "season" to season,
            "episode" to episode,
            "baseUrl" to baseUrl
        )

        return try {
            val rawResult = invokeOverrideForTest?.invoke(normalized, args)
                ?: VegaProviderSandbox.invokeModule(
                    providerValue = normalized,
                    moduleName = EXTRACT_MODULE_NAME,
                    exportName = EXTRACT_EXPORT_NAME,
                    args = args
                )
            if (rawResult == null || rawResult.isJsonNull) {
                Log.w(TAG, "Remote JS override for $normalized returned null; falling back")
                return null
            }
            val streams = parseStreamsResult(
                elem = rawResult,
                providerId = normalized,
                providerName = displayNameForProvider(normalized),
                fallbackTitle = title
            )
            streams.forEach(onStreamFound)
            streams
        } catch (t: Throwable) {
            Log.w(TAG, "Remote JS override for $normalized failed (${t.message}); falling back")
            null
        }
    }

    internal fun parseStreamsResult(
        elem: JsonElement?,
        providerId: String,
        providerName: String,
        fallbackTitle: String
    ): List<StreamItem> {
        val arr = when {
            elem == null || elem.isJsonNull -> return emptyList()
            elem.isJsonArray -> elem.asJsonArray
            elem.isJsonObject -> {
                val obj = elem.asJsonObject
                obj.get("streams")?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
            }
            else -> return emptyList()
        }

        val out = ArrayList<StreamItem>(arr.size())
        for (entry in arr) {
            if (!entry.isJsonObject) continue
            val obj = entry.asJsonObject
            val rawUrl = obj.stringOrNull("url")
                ?: obj.stringOrNull("link")
                ?: continue
            if (!rawUrl.startsWith("http://", ignoreCase = true) &&
                !rawUrl.startsWith("https://", ignoreCase = true)
            ) {
                continue
            }

            val serverName = obj.stringOrNull("serverName")
                ?: obj.stringOrNull("server")
                ?: providerName
            val rawQuality = obj.stringOrNull("qualityBadge")
                ?: obj.stringOrNull("quality")
                ?: ""
            val rawType = (obj.stringOrNull("mediaType")
                ?: obj.stringOrNull("type")
                ?: "").lowercase()
            val explicitMime = obj.stringOrNull("mimeType")

            val (mediaType, defaultMime) = when {
                rawType == "hls" || rawType == "m3u8" || rawUrl.contains(".m3u8", ignoreCase = true) ->
                    StreamMediaType.HLS to "application/vnd.apple.mpegurl"
                rawType == "dash" || rawType == "mpd" || rawUrl.contains(".mpd", ignoreCase = true) ->
                    StreamMediaType.DASH to "application/dash+xml"
                else ->
                    StreamMediaType.PROGRESSIVE to "video/mp4"
            }
            val mimeType = explicitMime ?: defaultMime

            val headersMap = LinkedHashMap<String, String>()
            obj.get("headers")?.takeIf { it.isJsonObject }?.asJsonObject?.entrySet()?.forEach { (k, v) ->
                if (v.isJsonPrimitive && !v.asString.isNullOrBlank()) {
                    headersMap[k] = v.asString
                }
            }
            val streamCookie = obj.stringOrNull("cookie")
            val stripDefaultReferer = obj.booleanOrFalse("stripDefaultReferer")

            val subtitles = parseSubtitles(obj.get("subtitles"))
            val qualityBadge = normalizeQualityBadge(rawQuality, serverName)

            val title = obj.stringOrNull("title") ?: fallbackTitle
            val audioLanguages = parseStringList(obj.get("audioLanguages")).ifEmpty {
                AudioLanguageDetector.detectLanguages(title, serverName, rawQuality)
            }
            val isMulti = if (obj.has("isMultiAudio")) {
                obj.booleanOrFalse("isMultiAudio")
            } else {
                AudioLanguageDetector.isMultiAudio(title, serverName, rawQuality)
            }
            val audioInfo = obj.stringOrNull("audioInfo") ?: defaultAudioLabel(audioLanguages, isMulti)
            val isDirectFile = if (obj.has("isDirectFile")) {
                obj.booleanOrFalse("isDirectFile")
            } else {
                mediaType == StreamMediaType.PROGRESSIVE
            }

            out.add(
                StreamItem(
                    url = rawUrl,
                    headers = headersMap,
                    cookie = streamCookie,
                    mediaType = mediaType,
                    mimeType = mimeType,
                    title = title,
                    subtitles = subtitles,
                    providerId = providerId,
                    providerName = providerName,
                    serverName = serverName,
                    qualityBadge = qualityBadge,
                    audioInfo = audioInfo,
                    audioLanguages = audioLanguages,
                    isMultiAudio = isMulti,
                    isDirectFile = isDirectFile,
                    stripDefaultReferer = stripDefaultReferer
                )
            )
        }
        return out
    }

    private fun parseSubtitles(elem: JsonElement?): List<SubtitleItem> {
        val arr = elem?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        val list = mutableListOf<SubtitleItem>()
        for (subEl in arr) {
            if (!subEl.isJsonObject) continue
            val obj = subEl.asJsonObject
            val subUrl = obj.stringOrNull("url") ?: obj.stringOrNull("uri") ?: continue
            if (!subUrl.startsWith("http://", ignoreCase = true) &&
                !subUrl.startsWith("https://", ignoreCase = true)
            ) {
                continue
            }
            val lang = obj.stringOrNull("language") ?: "und"
            val label = obj.stringOrNull("label") ?: obj.stringOrNull("title") ?: "Subtitle"
            val mime = obj.stringOrNull("mimeType")
                ?: obj.stringOrNull("type")
                ?: if (subUrl.contains(".vtt", ignoreCase = true)) "text/vtt" else "application/x-subrip"
            list.add(
                SubtitleItem(
                    url = subUrl,
                    language = lang,
                    label = label,
                    mimeType = mime,
                    source = SubtitleSource.SERVER
                )
            )
        }
        return list
    }

    private fun parseStringList(elem: JsonElement?): List<String> {
        val arr = elem?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        return arr.mapNotNull { it.takeIf { p -> p.isJsonPrimitive }?.asString?.trim()?.takeIf(String::isNotEmpty) }
    }

    private fun normalizeQualityBadge(rawQuality: String, serverName: String): String {
        return when {
            rawQuality.contains("2160") || rawQuality.contains("4k", ignoreCase = true) -> "4K"
            rawQuality.contains("1080") -> "1080p"
            rawQuality.contains("720") -> "720p"
            rawQuality.contains("480") -> "480p"
            rawQuality.contains("360") -> "360p"
            rawQuality.isNotBlank() && rawQuality.all { it.isDigit() } -> "${rawQuality}p"
            rawQuality.isNotBlank() -> rawQuality
            serverName.contains("1080") -> "1080p"
            serverName.contains("720") -> "720p"
            else -> "Auto"
        }
    }

    private fun defaultAudioLabel(audioLanguages: List<String>, isMulti: Boolean): String {
        if (isMulti) return "Multi-Audio"
        return when (audioLanguages.firstOrNull()) {
            "hi" -> "Hindi"
            "ta" -> "Tamil"
            "te" -> "Telugu"
            "ml" -> "Malayalam"
            "kn" -> "Kannada"
            "pa" -> "Punjabi"
            "ja" -> "Japanese"
            "ko" -> "Korean"
            "es" -> "Spanish"
            else -> ""
        }
    }

    private fun resolveBaseUrlForProvider(providerId: String): String {
        val key = when (providerId) {
            "moviebox_web" -> "moviebox"
            else -> providerId
        }
        return ProviderCloudSupport.getDynamicUrl(key, "")
    }

    internal fun displayNameForProvider(providerId: String): String {
        return when (providerId) {
            "vegamovies" -> "VegaMovies & MoviesDrive"
            "hdhub4u" -> "HDHub4u"
            "moviesmod" -> "MoviesMod"
            "moviebox_web" -> "MovieBox Web"
            "freekz" -> "Freekz StreamHub"
            "vidvault" -> "VidVault"
            "fmovies" -> "FMovies"
            "vegaplay" -> "VegaPlay"
            "zxcstream" -> "ZxcStream"
            "vidrift" -> "VidRift"
            "cinesrc" -> "CineSrc"
            "bingeapi" -> "BingeAPI"
            "vidsrc_mov" -> "VidSrc.mov"
            "vidprime" -> "VidPrime"
            "vidrock" -> "VidRock"
            "castle" -> "Castle"
            "cinejoy" -> "Cinejoy"
            "movy" -> "Movy"
            "netout" -> "NetOut"
            "bingr" -> "Bingr"
            "seven_movies" -> "7Movies"
            "arrow_tv" -> "ArrowTV"
            "dahmer_tv" -> "DahmerTV"
            "vidy" -> "Vidy"
            "vidlink" -> "VidLink"
            "vidfast" -> "VidFast"
            else -> providerId
        }
    }

    private fun JsonObject.stringOrNull(key: String): String? {
        val el = get(key) ?: return null
        if (!el.isJsonPrimitive) return null
        return el.asString?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun JsonObject.booleanOrFalse(key: String): Boolean {
        val el = get(key) ?: return false
        if (!el.isJsonPrimitive) return false
        return runCatching { el.asBoolean }.getOrDefault(false)
    }
}
