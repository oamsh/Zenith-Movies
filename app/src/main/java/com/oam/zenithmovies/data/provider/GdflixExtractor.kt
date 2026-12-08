package com.oam.zenithmovies.data.provider

import android.util.Log
import androidx.media3.common.MimeTypes
import com.google.gson.JsonParser
import com.oam.zenithmovies.core.network.NetworkClient
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.CookieJar
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.net.URI
import java.net.URLDecoder
import java.util.concurrent.TimeUnit

/**
 * Resolves GDFlix locker links used by MoviesDrive fallback (`ResumeBot`, `ResumeCloud`,
 * and `Instant Download`), mirroring `vega-providers/extractors/gdflix.ts`.
 */
internal object GdflixExtractor {

    private const val TAG = "GdflixExtractor"
    private const val DEFAULT_PHPSESSID = "PHPSESSID=7e9658ce7c805dab5bbcea9046f7f308"

    private val client: OkHttpClient by lazy {
        NetworkClient.buildBaseClient()
            .cookieJar(CookieJar.NO_COOKIES)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val noRedirectClient: OkHttpClient by lazy {
        client.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    suspend fun extract(
        link: String,
        candidate: VegaMoviesProvider.VegaReleaseCandidate,
        audioBadge: String,
        detectedLangs: List<String>,
        isMulti: Boolean,
        htmlFetcher: (url: String, referer: String?) -> String?
    ): List<StreamItem> = withContext(Dispatchers.IO) {
        val streams = mutableListOf<StreamItem>()
        try {
            val baseUrl = extractOrigin(link)
            val initialHtml = htmlFetcher(link, baseUrl) ?: return@withContext emptyList()
            var doc = Jsoup.parse(initialHtml)

            val onload = doc.selectFirst("body")?.attr("onload").orEmpty()
            if (onload.contains("location.replace")) {
                val replaced = onload.substringAfter("location.replace('", "").substringBefore("'")
                if (replaced.startsWith("http")) {
                    htmlFetcher(replaced, link)?.let { doc = Jsoup.parse(it) }
                }
            }

            // 1. ResumeBot / ResumeCloud (.btn-secondary)
            val resumeDrive = doc.selectFirst(".btn-secondary")?.attr("href").orEmpty()
            if (resumeDrive.isNotBlank()) {
                extractResumeLink(resumeDrive, baseUrl, candidate, audioBadge, detectedLangs, isMulti, htmlFetcher)
                    ?.let { streams.add(it) }
            }

            // 2. Instant Download (.btn-danger)
            val seed = doc.selectFirst(".btn-danger")?.attr("href").orEmpty()
            if (seed.startsWith("http")) {
                extractInstantDownloads(seed, link).forEach { directUrl ->
                    if (streams.none { it.url == directUrl }) {
                        streams.add(buildStream(directUrl, "Instant Download", candidate, audioBadge, detectedLangs, isMulti))
                    }
                }
            }
        } catch (e: Exception) {
            runCatching { Log.w(TAG, "GDFlix extraction error for $link: ${e.message}") }
        }
        streams
    }

    private fun extractResumeLink(
        resumeDrive: String,
        baseUrl: String,
        candidate: VegaMoviesProvider.VegaReleaseCandidate,
        audioBadge: String,
        detectedLangs: List<String>,
        isMulti: Boolean,
        htmlFetcher: (url: String, referer: String?) -> String?
    ): StreamItem? {
        return try {
            if (resumeDrive.contains("indexbot", ignoreCase = true)) {
                val botHtml = htmlFetcher(resumeDrive, baseUrl) ?: return null
                val token = Regex("""formData\.append\('token',\s*'([a-f0-9]+)'\)""").find(botHtml)
                    ?.groupValues?.getOrNull(1) ?: return null
                val pathId = Regex("""fetch\('/download\?id=([a-zA-Z0-9/+]+)'""").find(botHtml)
                    ?.groupValues?.getOrNull(1) ?: return null
                val botBase = resumeDrive.substringBefore("/download")
                val formBody = MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart("token", token)
                    .build()
                val req = Request.Builder()
                    .url("$botBase/download?id=$pathId")
                    .post(formBody)
                    .header("Referer", resumeDrive)
                    .header("Cookie", DEFAULT_PHPSESSID)
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return null
                    val url = JsonParser.parseString(resp.body?.string().orEmpty()).asJsonObject
                        .get("url")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                    if (url.startsWith("http")) {
                        buildStream(url, "ResumeBot", candidate, audioBadge, detectedLangs, isMulti)
                    } else null
                }
            } else {
                val url = if (resumeDrive.startsWith("http")) resumeDrive else "$baseUrl${if (resumeDrive.startsWith("/")) "" else "/"}$resumeDrive"
                val driveHtml = htmlFetcher(url, baseUrl) ?: return null
                val resumeLink = Jsoup.parse(driveHtml).selectFirst(".btn-success")?.attr("href").orEmpty()
                if (resumeLink.startsWith("http")) {
                    buildStream(resumeLink, "ResumeCloud", candidate, audioBadge, detectedLangs, isMulti)
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun extractInstantDownloads(seed: String, referer: String): List<String> {
        val found = mutableListOf<String>()
        if (seed.contains("url=")) {
            runCatching {
                val decoded = URLDecoder.decode(seed.substringAfter("url="), "UTF-8")
                if (decoded.startsWith("http")) found.add(decoded)
            }
        }
        try {
            val req = Request.Builder()
                .url(seed)
                .header("Referer", referer)
                .build()
            noRedirectClient.newCall(req).execute().use { resp ->
                val loc = resp.header("location") ?: resp.header("Location")
                if (!loc.isNullOrBlank()) {
                    val direct = if (loc.contains("url=")) {
                        runCatching { URLDecoder.decode(loc.substringAfter("url="), "UTF-8") }.getOrNull()
                    } else loc
                    if (!direct.isNullOrBlank() && direct.startsWith("http")) found.add(direct)
                } else {
                    val body = resp.body?.string().orEmpty()
                    val upPath = Regex("""window\.location\.href\s*=\s*["']([^"']+)["']""").find(body)
                        ?.groupValues?.getOrNull(1)
                    if (!upPath.isNullOrBlank()) {
                        val upUrl = if (upPath.startsWith("http")) upPath else "${extractOrigin(seed)}$upPath"
                        client.newCall(
                            Request.Builder().url(upUrl).header("Referer", seed).build()
                        ).execute().use { upResp ->
                            val loc2 = upResp.header("location") ?: upResp.header("Location")
                            val finalUpUrl = upResp.request.url.toString()
                            if (!loc2.isNullOrBlank() && loc2.startsWith("http")) {
                                found.add(loc2)
                            } else if (finalUpUrl != upUrl && (finalUpUrl.contains("googleusercontent", true) || finalUpUrl.contains(".mkv", true) || finalUpUrl.contains(".mp4", true))) {
                                found.add(finalUpUrl)
                            } else {
                                val dlBtn = Jsoup.parse(upResp.body?.string().orEmpty())
                                    .select("#downloadBtn, a.btn-danger, a.btn-success")
                                    .attr("href")
                                if (dlBtn.startsWith("http")) found.add(dlBtn)
                            }
                        }
                    }
                }
            }
        } catch (_: Exception) {}
        return found.distinct()
    }

    private fun extractOrigin(url: String): String {
        return try {
            val uri = URI(url)
            "${uri.scheme}://${uri.authority}"
        } catch (_: Exception) {
            url.substringBefore('/', url)
        }
    }

    private fun buildStream(
        url: String,
        serverName: String,
        candidate: VegaMoviesProvider.VegaReleaseCandidate,
        audioBadge: String,
        detectedLangs: List<String>,
        isMulti: Boolean
    ): StreamItem = StreamItem(
        url = url,
        mediaType = StreamMediaType.PROGRESSIVE,
        mimeType = MimeTypes.VIDEO_MATROSKA,
        title = candidate.fullTitle,
        providerId = "vegamovies",
        providerName = "VegaMovies",
        serverName = serverName,
        qualityBadge = candidate.qualityBadge,
        audioInfo = audioBadge,
        audioLanguages = detectedLangs,
        isMultiAudio = isMulti,
        isDirectFile = true
    )
}
