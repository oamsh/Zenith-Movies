package com.oam.zenithmovies.data.provider

import android.util.Log
import androidx.media3.common.MimeTypes
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import com.oam.zenithmovies.streaming.model.SubtitleItem
import com.oam.zenithmovies.streaming.model.SubtitleSource
import com.oam.zenithmovies.streaming.player.AudioLanguageDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Base64
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Castle Provider (`api.hlowb.com`):
 * Sub-second AES-128-CBC JSON API delivering 1080p/720p/480p HLS & MP4 streams
 * with multi-language audio tracks (English, Hindi, Tamil, Telugu) and native VTT subtitles.
 */
object CastleProvider {

    private const val TAG = "CastleProvider"
    private const val DEFAULT_API_BASE = "https://api.hlowb.com"
    private const val CHANNEL = "IndiaA"
    private const val CLIENT_TYPE = "1"
    private const val LANG = "en-US"
    private const val MODE = "1"
    private const val PACKAGE_NAME = "com.external.castle"
    private const val APP_MARKET = "GuanWang"
    private const val APK_SIGN_KEY = "ED0955EB04E67A1D9F3305B95454FED485261475"
    private const val ANDROID_VER = "13"
    private const val KEY_SUFFIX = "T!BgJB"
    private const val CASTLE_UA = "okhttp/4.9.0"
    private const val KEY_TTL_MS = 5 * 60_000L

    private val SERIES_TYPES = setOf("1", "3", "5")
    private val RESOLUTIONS = listOf("3" to "1080p", "2" to "720p", "1" to "480p")

    @Volatile
    private var cachedAesKey: ByteArray? = null
    @Volatile
    private var cachedKeyExpiresAtMs: Long = 0L

    @Volatile
    internal var extractionOverrideForTest:
        (suspend (title: String, year: String, isTv: Boolean, season: Int, episode: Int) -> List<StreamItem>)? = null

    internal fun resetForTest() {
        extractionOverrideForTest = null
        cachedAesKey = null
        cachedKeyExpiresAtMs = 0L
    }

    private val client by lazy {
        ProviderCloudSupport.sharedProviderClient.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    private fun apiBase(): String =
        ProviderCloudSupport.getDynamicUrl("castle", DEFAULT_API_BASE).trimEnd('/')

    internal fun deriveAesKey(securityKeyB64: String): ByteArray {
        val decoded = Base64.getMimeDecoder().decode(securityKeyB64.trim())
        val suffix = KEY_SUFFIX.toByteArray(Charsets.UTF_8)
        val out = ByteArray(16)
        var idx = 0
        for (b in decoded) {
            if (idx >= 16) break
            out[idx++] = b
        }
        for (b in suffix) {
            if (idx >= 16) break
            out[idx++] = b
        }
        return out
    }

    internal fun decryptPayload(rawBody: String, key: ByteArray): JsonObject? {
        val trimmed = rawBody.trim()
        val directObj = runCatching { JsonParser.parseString(trimmed).asJsonObject }.getOrNull()
        if (directObj != null && directObj.get("data")?.isJsonObject == true) {
            return directObj
        }
        val cipherB64 = directObj?.get("data")?.takeIf { it.isJsonPrimitive }?.asString ?: trimmed
        val plain = runCatching {
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            val keySpec = SecretKeySpec(key, "AES")
            cipher.init(Cipher.DECRYPT_MODE, keySpec, IvParameterSpec(key))
            val decrypted = cipher.doFinal(Base64.getMimeDecoder().decode(cipherB64))
            String(decrypted, Charsets.UTF_8)
        }.getOrNull() ?: return null
        val safeJson = plain.replace(Regex(""""([A-Za-z0-9_]*Id|id)"\s*:\s*(-?\d+)"""), """"$1":"$2"""")
        return runCatching { JsonParser.parseString(safeJson).asJsonObject }.getOrNull()
    }

    private fun getSecurityKey(): ByteArray? {
        val now = System.currentTimeMillis()
        cachedAesKey?.let { key ->
            if (cachedKeyExpiresAtMs > now) return key
        }
        val url = "${apiBase()}/v0.1/system/getSecurityKey/1?channel=$CHANNEL&clientType=$CLIENT_TYPE&lang=$LANG"
        val body = runCatching {
            val req = Request.Builder().url(url).header("User-Agent", CASTLE_UA).build()
            client.newCall(req).execute().use { resp -> if (resp.isSuccessful) resp.body?.string() else null }
        }.getOrNull() ?: return null

        val dataB64 = runCatching {
            val obj = JsonParser.parseString(body).asJsonObject
            if (obj.get("code")?.asInt != 200) return null
            obj.get("data")?.asString
        }.getOrNull() ?: return null

        val derived = runCatching { deriveAesKey(dataB64) }.getOrNull() ?: return null
        cachedAesKey = derived
        cachedKeyExpiresAtMs = now + KEY_TTL_MS
        return derived
    }

    private fun getDecrypted(url: String, key: ByteArray): JsonObject? {
        val raw = runCatching {
            val req = Request.Builder().url(url).header("User-Agent", CASTLE_UA).build()
            client.newCall(req).execute().use { resp -> if (resp.isSuccessful) resp.body?.string() else null }
        }.getOrNull() ?: return null
        return decryptPayload(raw, key)
    }

    private fun postDecrypted(url: String, jsonBody: String, key: ByteArray): JsonObject? {
        val raw = runCatching {
            val req = Request.Builder()
                .url(url)
                .post(jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("User-Agent", CASTLE_UA)
                .build()
            client.newCall(req).execute().use { resp -> if (resp.isSuccessful) resp.body?.string() else null }
        }.getOrNull() ?: return null
        return decryptPayload(raw, key)
    }

    private fun unwrapDataObject(envelope: JsonObject?): JsonObject? {
        val outer = envelope?.getAsJsonObject("data") ?: return null
        val inner = outer.get("data")?.takeIf { it.isJsonObject }?.asJsonObject
        return if (inner != null && (inner.has("episodes") || inner.has("seasons") || inner.has("videoUrl") || inner.has("rows"))) {
            inner
        } else {
            outer
        }
    }

    internal fun pickBestSearchMatchId(
        searchEnvelope: JsonObject?,
        title: String,
        year: String,
        isTv: Boolean
    ): String? {
        val outer = searchEnvelope?.getAsJsonObject("data") ?: return null
        val rows = outer.getAsJsonArray("rows")
            ?: outer.getAsJsonObject("data")?.getAsJsonArray("rows")
            ?: return null

        val targetNorm = normalizeWords(title)
        var bestId: String? = null
        var bestScore = Int.MIN_VALUE

        for (el in rows) {
            val obj = el.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val id = obj.get("id")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            val rowTitle = (obj.get("title")?.takeIf { !it.isJsonNull }?.asString
                ?: obj.get("name")?.takeIf { !it.isJsonNull }?.asString).orEmpty().trim()
            if (id.isBlank() || rowTitle.isBlank()) continue

            val movieType = obj.get("movieType")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
            val rowIsTv = movieType in SERIES_TYPES
            if (isTv != rowIsTv && !TitleMatcher.isTitleMatch(title, rowTitle, isTv = isTv)) continue

            var score = if (isTv == rowIsTv) 100 else -100
            val candNorm = normalizeWords(rowTitle)
            score += when {
                candNorm == targetNorm -> 500
                TitleMatcher.isTitleMatch(title, rowTitle, isTv = isTv) -> 260
                candNorm.startsWith(targetNorm) -> 150
                else -> -200
            }
            if (score > bestScore) {
                bestScore = score
                bestId = id
            }
        }
        return if (bestScore > 0) bestId else null
    }

    suspend fun extractStreams(
        title: String,
        year: String,
        isTv: Boolean,
        season: Int,
        episode: Int,
        onStreamFound: (StreamItem) -> Unit = {}
    ): List<StreamItem> = withContext(Dispatchers.IO) {
        if (title.isBlank()) return@withContext emptyList()
        extractionOverrideForTest?.let { override ->
            val mocked = override(title, year, isTv, season, episode)
            mocked.forEach(onStreamFound)
            return@withContext mocked
        }

        val key = getSecurityKey() ?: return@withContext emptyList()
        val encoded = URLEncoder.encode(title.trim(), "UTF-8")
        val searchUrl = "${apiBase()}/film-api/v1.1.0/movie/searchByKeyword?channel=$CHANNEL&clientType=$CLIENT_TYPE&clientType=$CLIENT_TYPE&keyword=$encoded&lang=$LANG&mode=$MODE&packageName=$PACKAGE_NAME&page=1&size=20"
        val searchEnv = getDecrypted(searchUrl, key)
        var movieId = pickBestSearchMatchId(searchEnv, title, year, isTv) ?: return@withContext emptyList()

        var details = unwrapDataObject(fetchDetails(movieId, key)) ?: return@withContext emptyList()
        val sNum = season.coerceAtLeast(1)
        val epNum = episode.coerceAtLeast(1)

        if (isTv) {
            val seasonMatchId = details.getAsJsonArray("seasons")
                ?.mapNotNull { it.takeIf { s -> s.isJsonObject }?.asJsonObject }
                ?.firstOrNull { it.get("number")?.takeIf { n -> !n.isJsonNull }?.asInt == sNum }
                ?.get("movieId")?.takeIf { !it.isJsonNull }?.asString?.trim()
            if (!seasonMatchId.isNullOrBlank() && seasonMatchId != movieId) {
                movieId = seasonMatchId
                details = unwrapDataObject(fetchDetails(movieId, key)) ?: return@withContext emptyList()
            }
        }

        val episodesArr = details.getAsJsonArray("episodes") ?: return@withContext emptyList()
        val episodeObjs = episodesArr.mapNotNull { it.takeIf { e -> e.isJsonObject }?.asJsonObject }
        if (episodeObjs.isEmpty()) return@withContext emptyList()

        val targetEp = if (isTv) {
            episodeObjs.firstOrNull { it.get("number")?.takeIf { n -> !n.isJsonNull }?.asInt == epNum }
                ?: episodeObjs.getOrNull(epNum - 1)
                ?: episodeObjs.first()
        } else {
            episodeObjs.first()
        }
        val epId = targetEp.get("id")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        if (epId.isBlank()) return@withContext emptyList()

        val subs = parseSubtitles(targetEp)
        val tracks = targetEp.getAsJsonArray("tracks")
            ?.mapNotNull { it.takeIf { t -> t.isJsonObject }?.asJsonObject }
            .orEmpty()
        val perLang = tracks.any { it.get("existIndividualVideo")?.takeIf { f -> !f.isJsonNull }?.asBoolean == true }

        val queries = if (perLang) {
            tracks.mapNotNull { t ->
                val lid = t.get("languageId")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                if (lid.isBlank()) return@mapNotNull null
                val lName = t.get("languageName")?.takeIf { !it.isJsonNull }?.asString
                    ?: t.get("abbreviate")?.takeIf { !it.isJsonNull }?.asString
                    ?: "Audio"
                lid as String? to lName
            }.take(4)
        } else {
            val allLangNames = tracks.mapNotNull { t ->
                t.get("languageName")?.takeIf { !it.isJsonNull }?.asString
                    ?: t.get("abbreviate")?.takeIf { !it.isJsonNull }?.asString
            }.distinct().joinToString(" + ").ifBlank { "English" }
            listOf(null to allLangNames)
        }

        val resolved = coroutineScope {
            queries.flatMap { (langId, langDisplay) ->
                RESOLUTIONS.map { (resCode, resLabel) ->
                    async {
                        fetchVideoStream(
                            key = key,
                            movieId = movieId,
                            episodeId = epId,
                            resCode = resCode,
                            resLabel = resLabel,
                            langId = langId,
                            langDisplay = langDisplay,
                            title = title,
                            subtitles = subs
                        )
                    }
                }
            }.awaitAll().filterNotNull()
        }.distinctBy { it.url }

        if (resolved.isNotEmpty()) {
            Log.i(TAG, "Resolved ${resolved.size} stream(s) for '$title' from Castle")
        }
        resolved.forEach(onStreamFound)
        resolved
    }

    private fun fetchDetails(movieId: String, key: ByteArray): JsonObject? {
        val url = "${apiBase()}/film-api/v1.9.9/movie?channel=$CHANNEL&clientType=$CLIENT_TYPE&clientType=$CLIENT_TYPE&lang=$LANG&movieId=${URLEncoder.encode(movieId, "UTF-8")}&packageName=$PACKAGE_NAME"
        return getDecrypted(url, key)
    }

    private fun fetchVideoStream(
        key: ByteArray,
        movieId: String,
        episodeId: String,
        resCode: String,
        resLabel: String,
        langId: String?,
        langDisplay: String,
        title: String,
        subtitles: List<SubtitleItem>
    ): StreamItem? {
        val url = "${apiBase()}/film-api/v2.0.1/movie/getVideo2?clientType=$CLIENT_TYPE&packageName=$PACKAGE_NAME&channel=$CHANNEL&lang=$LANG"
        val bodyObj = JSONObject()
            .put("mode", MODE)
            .put("appMarket", APP_MARKET)
            .put("clientType", CLIENT_TYPE)
            .put("woolUser", "false")
            .put("apkSignKey", APK_SIGN_KEY)
            .put("androidVersion", ANDROID_VER)
            .put("movieId", movieId)
            .put("episodeId", episodeId)
            .put("isNewUser", "true")
            .put("resolution", resCode)
            .put("packageName", PACKAGE_NAME)
        if (!langId.isNullOrBlank()) {
            bodyObj.put("languageId", langId)
        }
        val env = postDecrypted(url, bodyObj.toString(), key) ?: return null
        val data = unwrapDataObject(env) ?: return null
        if (data.get("permissionDenied")?.takeIf { !it.isJsonNull }?.asBoolean == true) return null
        val videoUrl = data.get("videoUrl")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        if (!videoUrl.startsWith("http", true)) return null
        if (videoUrl.contains("preview", ignoreCase = true)) return null

        val isHls = videoUrl.contains(".m3u8", true)
        val detectedLangs = AudioLanguageDetector.detectLanguagesFromText(langDisplay)
        val isMulti = detectedLangs.size > 1 || langDisplay.contains("+")
        val badge = AudioLanguageDetector.buildAudioBadge(detectedLangs, langDisplay)

        return StreamItem(
            url = videoUrl,
            headers = mapOf("User-Agent" to CASTLE_UA),
            mediaType = if (isHls) StreamMediaType.HLS else StreamMediaType.PROGRESSIVE,
            mimeType = if (isHls) MimeTypes.APPLICATION_M3U8 else MimeTypes.VIDEO_MP4,
            title = title,
            subtitles = subtitles,
            providerId = "castle",
            providerName = "Castle",
            serverName = "Castle $resLabel",
            qualityBadge = resLabel,
            audioInfo = badge,
            audioLanguages = detectedLangs,
            isMultiAudio = isMulti,
            isDirectFile = !isHls
        )
    }

    private fun parseSubtitles(epObj: JsonObject): List<SubtitleItem> {
        val arr = epObj.getAsJsonArray("subtitles") ?: return emptyList()
        return arr.mapNotNull { el ->
            val obj = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val url = obj.get("url")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            if (!url.startsWith("http", true)) return@mapNotNull null
            val lang = obj.get("abbreviate")?.takeIf { !it.isJsonNull }?.asString
                ?: obj.get("title")?.takeIf { !it.isJsonNull }?.asString
                ?: "en"
            val label = obj.get("title")?.takeIf { !it.isJsonNull }?.asString ?: lang
            SubtitleItem(
                url = url,
                language = lang.trim().lowercase(Locale.US),
                label = label.trim(),
                mimeType = if (url.contains(".srt", true)) MimeTypes.APPLICATION_SUBRIP else MimeTypes.TEXT_VTT,
                source = SubtitleSource.SERVER
            )
        }.distinctBy { it.url }
    }

    private fun normalizeWords(input: String): String =
        input.lowercase(Locale.US).replace(Regex("""[^a-z0-9]"""), " ").replace(Regex("""\s+"""), " ").trim()
}
