package com.oam.zenithmovies.data.provider

import android.util.Log
import androidx.media3.common.MimeTypes
import com.google.gson.JsonParser
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import com.oam.zenithmovies.streaming.player.AudioLanguageDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * VidVault Direct MKV/MP4 CDN Provider (`vidvault.to`):
 * High-speed JSON API (`/api/movie/{tmdbId}` & `/api/tv/{tmdbId}/{season}/{episode}`)
 * returning direct Cloudflare Workers Matroska/MP4 streams with resolution & size metadata.
 */
object VidVaultProvider {

    private const val TAG = "VidVaultProvider"
    private const val PROVIDER_ID = "vidvault"
    private const val PROVIDER_NAME = "VidVault"
    private const val DEFAULT_BASE_URL = "https://vidvault.to"

    @Volatile
    internal var httpClientOverrideForTest: OkHttpClient? = null

    @Volatile
    internal var extractionOverrideForTest:
        (suspend (tmdbId: Int, title: String, isTv: Boolean, season: Int, episode: Int) -> List<StreamItem>)? = null

    internal fun resetForTest() {
        httpClientOverrideForTest = null
        extractionOverrideForTest = null
    }

    private val defaultClient: OkHttpClient by lazy {
        ProviderCloudSupport.sharedProviderClient.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    private fun activeClient(): OkHttpClient = httpClientOverrideForTest ?: defaultClient

    internal fun buildApiUrl(
        tmdbId: Int,
        isTv: Boolean,
        season: Int,
        episode: Int,
        baseUrl: String = ProviderCloudSupport.getDynamicUrl(PROVIDER_ID, DEFAULT_BASE_URL, activeClient()).trimEnd('/')
    ): String {
        val cleanBase = baseUrl.trimEnd('/')
        return if (isTv) {
            val sNum = season.coerceAtLeast(1)
            val eNum = episode.coerceAtLeast(1)
            "$cleanBase/api/tv/$tmdbId/$sNum/$eNum"
        } else {
            "$cleanBase/api/movie/$tmdbId"
        }
    }

    internal fun parseApiJson(
        rawJson: String,
        title: String,
        baseUrl: String = DEFAULT_BASE_URL
    ): List<StreamItem> {
        val root = runCatching { JsonParser.parseString(rawJson).asJsonObject }.getOrNull() ?: return emptyList()
        val files = root.getAsJsonArray("files") ?: return emptyList()
        val cleanBase = baseUrl.trimEnd('/')
        val playbackHeaders = mapOf(
            "User-Agent" to ProviderCloudSupport.DESKTOP_USER_AGENT,
            "Referer" to "$cleanBase/"
        )

        val out = ArrayList<StreamItem>(files.size())
        val seenUrls = HashSet<String>()
        for (el in files) {
            if (!el.isJsonObject) continue
            val obj = el.asJsonObject
            val rawUrl = obj.get("url")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            if (!rawUrl.startsWith("http", ignoreCase = true) || !seenUrls.add(rawUrl)) continue

            val qualityRaw = obj.get("quality")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            val qualityBadge = ProviderCloudSupport.normalizeQualityBadge("$qualityRaw $rawUrl")
            val sizeStr = obj.get("size")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            val languageRaw = obj.get("language")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()

            val mimeType = when {
                rawUrl.contains(".mp4", ignoreCase = true) -> MimeTypes.VIDEO_MP4
                rawUrl.contains(".webm", ignoreCase = true) -> MimeTypes.VIDEO_WEBM
                else -> MimeTypes.VIDEO_MATROSKA
            }
            val detectedLangs = AudioLanguageDetector.detectLanguagesFromText("$title $languageRaw")
            val audioBadge = AudioLanguageDetector.buildAudioBadge(detectedLangs, languageRaw)
            val isMultiAudio = detectedLangs.size > 1 ||
                languageRaw.contains("dual", ignoreCase = true) ||
                languageRaw.contains("multi", ignoreCase = true)

            val serverLabel = if (sizeStr.isNotBlank()) {
                "VidVault $qualityBadge ($sizeStr)"
            } else {
                "VidVault $qualityBadge"
            }

            out.add(
                StreamItem(
                    url = rawUrl,
                    headers = playbackHeaders,
                    mediaType = StreamMediaType.PROGRESSIVE,
                    mimeType = mimeType,
                    title = title,
                    providerId = PROVIDER_ID,
                    providerName = PROVIDER_NAME,
                    serverName = serverLabel,
                    qualityBadge = qualityBadge,
                    audioInfo = audioBadge,
                    audioLanguages = detectedLangs,
                    isMultiAudio = isMultiAudio,
                    isDirectFile = true
                )
            )
        }
        return out.sortedByDescending { ProviderCloudSupport.qualityRank(it.qualityBadge) }
    }

    private suspend fun awaitJson(req: Request): String? = suspendCancellableCoroutine { cont ->
        val call = activeClient().newCall(req)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resume(null)
            }

            override fun onResponse(call: Call, response: Response) {
                val body = response.use { resp ->
                    if (resp.isSuccessful) resp.body?.string() else null
                }
                if (cont.isActive) cont.resume(body)
            }
        })
    }

    suspend fun extractStreams(
        tmdbId: Int,
        title: String,
        isTv: Boolean,
        season: Int,
        episode: Int,
        onStreamFound: (StreamItem) -> Unit = {}
    ): List<StreamItem> = withContext(Dispatchers.IO) {
        if (tmdbId <= 0) return@withContext emptyList()
        extractionOverrideForTest?.let { override ->
            val mocked = override(tmdbId, title, isTv, season, episode)
            mocked.forEach(onStreamFound)
            return@withContext mocked
        }

        val base = ProviderCloudSupport.getDynamicUrl(PROVIDER_ID, DEFAULT_BASE_URL, activeClient()).trimEnd('/')
        val apiUrl = buildApiUrl(tmdbId, isTv, season, episode, base)
        val rawJson = withTimeoutOrNull(7_000L) {
            val req = Request.Builder()
                .url(apiUrl)
                .header("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
                .header("Accept", "application/json")
                .header("Referer", "$base/")
                .header("Origin", base)
                .build()
            awaitJson(req)
        } ?: return@withContext emptyList()

        val parsed = parseApiJson(rawJson, title, base)
        parsed.forEach(onStreamFound)
        if (parsed.isNotEmpty()) {
            Log.i(TAG, "Resolved ${parsed.size} stream(s) for tmdb=$tmdbId from VidVault")
        }
        parsed
    }
}
