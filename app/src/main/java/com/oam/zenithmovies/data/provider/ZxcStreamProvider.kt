package com.oam.zenithmovies.data.provider

import android.util.Log
import androidx.media3.common.MimeTypes
import com.google.gson.JsonArray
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Collections
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Direct API provider for ZxcStream (`https://zxcstream.cc` + `https://vidstuck.cc`).
 *
 * Uses the obfuscated CryptoJS/AES token handshake across both direct backends (`orion`, `ursa`,
 * `atlas`, `daedalus`, `andromeda`), supports multi-resolution 4K/1080p/480p/360p MP4, master HLS,
 * and MPEG-DASH sources, queries multi-audio dub tracks (`hi`, `en`, `ta`, `te`), and fetches
 * subtitles with VDRK fallback.
 */
object ZxcStreamProvider {

    private const val TAG = "ZxcStreamProvider"
    const val PROVIDER_ID = "zxcstream"
    const val PROVIDER_NAME = "ZxcStream"
    internal const val DEFAULT_ZXC_BASE_URL = "https://zxcstream.cc"
    internal const val DEFAULT_VIDSTUCK_BASE_URL = "https://vidstuck.cc"
    private const val DEFAULT_SUB_VDRK_URL = "https://sub.vdrk.site/v2"

    private const val CRYPTO_PASSPHRASE =
        "7f4c9e2a81d63b05c4f7a9e8126d3b50e1a8c7f23d9465ab0c6e9f1d4a7b832c"
    private const val VIDSTUCK_RESPONSE_KEY = "33f073c55f6d79123165c2153a4cd578"

    // Exact FIELD_MAP from zxcstream.cc module 0x1340f
    private const val ZXC_F_ID = "a8f31c9e72d64b0125233a3b1"
    private const val ZXC_F_TOKEN = "d5b92e71a4c331223096384c20"
    private const val ZXC_F_TS = "7c4e91b2d8f53603ae12218f306"
    private const val ZXC_F_SRV_TOKEN = "e2a76d4c91b384d3212c523b8406"
    private const val ZXC_F_TITLE = "9f3b72d1c6e532923e4123c6583f20"
    private const val ZXC_F_YEAR = "b6d28f41a947049262b31012"
    private const val ZXC_F_SEASON = "3e8a51d3cf4e5f722393c41210"
    private const val ZXC_F_EPISODE = "f1c74b9281f5a7293b640d12"
    private const val ZXC_F_IMDB = "6d2f9153a334d1f8223e3745c1210"
    private const val ZXC_F_PATH = "c8a35f7e23a3c6e73429223d531012"
    private const val ZXC_F_MEDIA_TYPE = "2e44503e19d234a332337b54812c610"
    private const val ZXC_F_DATE = "a4d821e9f246c8154e7223012"

    // Exact field names from vidstuck.cc player chunk
    private const val VID_F_ID = "a8f31c9e72d64b0125233a3b1"
    private const val VID_F_MEDIA_TYPE = "2e44503e19d234a332337b54812c610"
    private const val VID_F_PATH = "c8a35f7e23a3c6e73429223d531012"
    private const val VID_F_TS = "7c4e91b2d8f53603ae12218f306"
    private const val VID_F_TOKEN = "e2a76d4c91b384d3212c523b8406"
    private const val VID_F_TITLE = "9f3b72d1c6e532923e4123c6583f20"
    private const val VID_F_YEAR = "b6d28f41a947049262b31012"
    private const val VID_F_SEASON = "3e8a51d3cf4e5f722393c41210"
    private const val VID_F_EPISODE = "f1c74b9281f5a7293b640d12"
    private const val VID_F_DATE = "a4d821e9f246c8154e7223012"
    private const val VID_F_IMDB = "6d2f9153a334d1f8223e3745c1210"

    private const val VIDSTUCK_TOKEN_PATH = "/backend/techies"
    private const val VIDSTUCK_BODY_TOKEN_KEY = "terrorblade"
    private const val VIDSTUCK_MEDIA_ORIGIN_HEADER = "streamgate\u00a0"
    private const val VIDSTUCK_PLAYER_SOURCE_HEADER = "videngine\u00a0"

    private val ZXC_SERVERS = listOf("orion", "ursa", "atlas")
    private val VIDSTUCK_SERVERS = listOf("orion", "ursa", "atlas", "daedalus", "andromeda")
    private val PREFERRED_DUB_PRIORITY = listOf("hi", "en", "ta", "te")

    private val httpClient: OkHttpClient by lazy {
        ProviderCloudSupport.sharedProviderClient.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(9, TimeUnit.SECONDS)
            // BridgeInterceptor runs Request.newBuilder() which trims trailing NBSP (\u00a0) from
            // headers; restore the exact raw Vidstuck handshake headers right before wire transmission.
            .addNetworkInterceptor { chain ->
                val req = chain.request()
                if (req.url.encodedPath.contains("/backend/servers/")) {
                    val merged = ArrayList<Pair<String, String>>(req.headers.size + 2)
                    for (i in 0 until req.headers.size) {
                        merged.add(req.headers.name(i) to req.headers.value(i))
                    }
                    merged.add("x-media-origin" to VIDSTUCK_MEDIA_ORIGIN_HEADER)
                    merged.add("x-player-source" to VIDSTUCK_PLAYER_SOURCE_HEADER)
                    val restoredHeaders = HlsManifestInspectHelper.buildRawHeaders(merged)
                    val restoredReq = HlsManifestInspectHelper.buildRawRequest(req.url, req.method, restoredHeaders, req.body)
                    chain.proceed(restoredReq)
                } else {
                    chain.proceed(req)
                }
            }
            .build()
    }

    @Volatile
    internal var httpClientOverrideForTest: OkHttpClient? = null

    @Volatile
    internal var zxcBaseUrlOverrideForTest: String? = null

    @Volatile
    internal var vidstuckBaseUrlOverrideForTest: String? = null

    @Volatile
    internal var extractionOverrideForTest:
        (suspend (tmdbId: Int, title: String, isTv: Boolean, season: Int, episode: Int) -> List<StreamItem>)? = null

    internal fun resetForTest() {
        httpClientOverrideForTest = null
        zxcBaseUrlOverrideForTest = null
        vidstuckBaseUrlOverrideForTest = null
        extractionOverrideForTest = null
    }

    private fun activeClient(): OkHttpClient = httpClientOverrideForTest ?: httpClient

    private fun activeZxcBaseUrl(): String =
        (zxcBaseUrlOverrideForTest ?: ProviderCloudSupport.getDynamicUrl(PROVIDER_ID, DEFAULT_ZXC_BASE_URL, activeClient())).trimEnd('/')

    private fun activeVidstuckBaseUrl(): String =
        (vidstuckBaseUrlOverrideForTest ?: ProviderCloudSupport.getDynamicUrl("zxcstream_vidstuck", DEFAULT_VIDSTUCK_BASE_URL, activeClient())).trimEnd('/')

    internal data class DubOption(
        val code: String,
        val name: String,
        val isOriginal: Boolean
    )

    internal data class RawZxcLink(
        val url: String,
        val mediaType: String,
        val qualityBadge: String,
        val serverKey: String,
        val backendHost: String,
        val audioCode: String,
        val audioLabel: String
    )

    internal data class ParsedSourceEnvelope(
        val links: List<RawZxcLink>,
        val dubs: List<DubOption>,
        val subtitles: List<SubtitleItem>
    )

    /**
     * Encrypts [plaintext] in CryptoJS OpenSSL passphrase format (`Salted__` + 8-byte salt +
     * AES-256-CBC using EVP_BytesToKey MD5) matching `CryptoJS.AES.encrypt(txt, passphrase)`.
     */
    internal fun cryptoJsEncrypt(plaintext: String, passphrase: String = CRYPTO_PASSPHRASE): String {
        val salt = ByteArray(8)
        SecureRandom().nextBytes(salt)
        val (key, iv) = evpBytesToKey(passphrase.toByteArray(Charsets.UTF_8), salt)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        val encrypted = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val out = ByteArray(8 + salt.size + encrypted.size)
        System.arraycopy("Salted__".toByteArray(Charsets.US_ASCII), 0, out, 0, 8)
        System.arraycopy(salt, 0, out, 8, salt.size)
        System.arraycopy(encrypted, 0, out, 16, encrypted.size)
        return Base64.getEncoder().encodeToString(out)
    }

    internal fun cryptoJsDecrypt(ciphertext: String, passphrase: String): String? {
        val trimmed = ciphertext.trim()
        if (trimmed.isBlank()) return null
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("/")
        ) {
            return trimmed
        }
        return runCatching {
            if (trimmed.startsWith("v3_")) {
                val raw = Base64.getMimeDecoder().decode(trimmed.substring(3))
                if (raw.size <= 16) return@runCatching null
                val iv = raw.copyOfRange(0, 16)
                val body = raw.copyOfRange(16, raw.size)
                val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                cipher.init(
                    Cipher.DECRYPT_MODE,
                    SecretKeySpec(passphrase.toByteArray(Charsets.UTF_8), "AES"),
                    IvParameterSpec(iv)
                )
                return@runCatching String(cipher.doFinal(body), Charsets.UTF_8)
            }

            val raw = Base64.getMimeDecoder().decode(trimmed)
            if (raw.size <= 16) return@runCatching null
            val header = String(raw, 0, 8, Charsets.US_ASCII)
            if (header != "Salted__") return@runCatching null
            val salt = raw.copyOfRange(8, 16)
            val ct = raw.copyOfRange(16, raw.size)
            val (key, iv) = evpBytesToKey(passphrase.toByteArray(Charsets.UTF_8), salt)
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        }.getOrNull()
    }

    private fun evpBytesToKey(password: ByteArray, salt: ByteArray): Pair<ByteArray, ByteArray> {
        val md = MessageDigest.getInstance("MD5")
        val collected = ByteArray(48)
        var offset = 0
        var prev = ByteArray(0)
        while (offset < collected.size) {
            md.reset()
            if (prev.isNotEmpty()) md.update(prev)
            md.update(password)
            md.update(salt)
            prev = md.digest()
            val copyLen = minOf(prev.size, collected.size - offset)
            System.arraycopy(prev, 0, collected, offset, copyLen)
            offset += copyLen
        }
        return collected.copyOfRange(0, 32) to collected.copyOfRange(32, 48)
    }

    internal fun parseSourcesEnvelope(
        rawJson: String,
        serverKey: String,
        backendHost: String,
        decryptKey: String,
        forcedAudioCode: String? = null,
        forcedAudioLabel: String? = null
    ): ParsedSourceEnvelope {
        val root = runCatching { JsonParser.parseString(rawJson).asJsonObject }.getOrNull()
            ?: return ParsedSourceEnvelope(emptyList(), emptyList(), emptyList())

        val dubs = ArrayList<DubOption>()
        var defaultAudioCode = forcedAudioCode ?: "en"
        var defaultAudioLabel = forcedAudioLabel ?: "Original Audio"
        root.get("dubs")?.takeIf { it.isJsonArray }?.asJsonArray?.forEach { el ->
            val obj = el?.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
            val typeInt = obj.intOrNull("type") ?: 0
            if (typeInt != 0) return@forEach // type=1 entries are subtitles
            val code = (obj.stringOrNull("lanCode") ?: obj.stringOrNull("lang")).orEmpty().trim()
            val name = (obj.stringOrNull("lanName") ?: obj.stringOrNull("name")).orEmpty().trim()
            val original = obj.get("original")?.takeIf { it.isJsonPrimitive }?.asBoolean == true
            if (code.isBlank()) return@forEach
            val normCode = AudioLanguageDetector.normalizeLanguageCode(code)
            dubs.add(DubOption(code = code, name = name.ifBlank { normCode }, isOriginal = original))
            if (original && forcedAudioCode == null) {
                defaultAudioCode = normCode
                defaultAudioLabel = AudioLanguageDetector.getDisplayLanguage(normCode)
            }
        }

        val inlineSubs = ArrayList<SubtitleItem>()
        collectCaptionsArray(root.get("subtitles") ?: root.get("captions"), inlineSubs)

        val links = ArrayList<RawZxcLink>()
        val linksArr = root.get("links")?.takeIf { it.isJsonArray }?.asJsonArray ?: JsonArray()
        for (el in linksArr) {
            val obj = el?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val encLink = obj.stringOrNull("link") ?: obj.stringOrNull("url") ?: continue
            val decrypted = cryptoJsDecrypt(encLink, decryptKey) ?: continue
            val absUrl = HlsManifestInspectHelper.resolveRelativeUri(decrypted, backendHost)
            if (!absUrl.startsWith("http", ignoreCase = true)) continue

            val rawType = obj.stringOrNull("type")?.lowercase(Locale.US) ?: "mp4"
            val resNum = obj.intOrNull("resolution") ?: 0
            val qualityBadge = when {
                resNum >= 2000 -> "4K"
                resNum > 0 -> FMoviesProvider.normalizeQualityLabel(resNum.toString())
                else -> obj.stringOrNull("quality")?.let { FMoviesProvider.normalizeQualityLabel(it) } ?: "Auto"
            }

            links.add(
                RawZxcLink(
                    url = absUrl,
                    mediaType = rawType,
                    qualityBadge = qualityBadge,
                    serverKey = serverKey,
                    backendHost = backendHost,
                    audioCode = AudioLanguageDetector.normalizeLanguageCode(defaultAudioCode),
                    audioLabel = defaultAudioLabel
                )
            )
        }

        return ParsedSourceEnvelope(
            links = links,
            dubs = dubs,
            subtitles = inlineSubs.distinctBy { it.url }
        )
    }

    private fun collectCaptionsArray(el: com.google.gson.JsonElement?, out: MutableList<SubtitleItem>) {
        val arr = el?.takeIf { it.isJsonArray }?.asJsonArray ?: return
        for (item in arr) {
            val obj = item?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val url = obj.stringOrNull("url") ?: obj.stringOrNull("file") ?: continue
            val lang = obj.stringOrNull("lang") ?: obj.stringOrNull("language") ?: obj.stringOrNull("display")
            val label = obj.stringOrNull("display") ?: obj.stringOrNull("label") ?: obj.stringOrNull("language")
            HlsManifestInspectHelper.buildSubtitleItem(
                url = url,
                language = lang,
                label = label,
                source = SubtitleSource.SERVER
            )?.let { out.add(it) }
        }
    }

    suspend fun extractStreams(
        tmdbId: Int,
        title: String,
        year: String? = null,
        imdbId: String? = null,
        isTv: Boolean = false,
        season: Int = 1,
        episode: Int = 1,
        onStreamFound: (StreamItem) -> Unit = {}
    ): List<StreamItem> = withContext(Dispatchers.IO) {
        if (tmdbId <= 0) return@withContext emptyList()
        extractionOverrideForTest?.let { override ->
            val mocked = override(tmdbId, title, isTv, season, episode)
            mocked.forEach(onStreamFound)
            return@withContext mocked
        }

        val client = activeClient()
        val zxcBase = activeZxcBaseUrl()
        val vidstuckBase = activeVidstuckBaseUrl()
        val mediaType = if (isTv) "tv" else "movie"
        val cleanYear = year?.trim()?.takeIf { it.length == 4 } ?: "2024"
        val releaseDate = "$cleanYear-01-01"
        val cleanTitle = title.trim().ifBlank { "Movie" }

        val seenRawKeys = Collections.synchronizedSet(HashSet<String>())
        val seenUrls = Collections.synchronizedSet(HashSet<String>())
        val collected = Collections.synchronizedList(ArrayList<StreamItem>())
        val discoveredSubs = Collections.synchronizedList(ArrayList<SubtitleItem>())
        var fetchedSubsFinal: List<SubtitleItem> = emptyList()

        coroutineScope {
            val subDef = async {
                fetchVidstuckAndVdrkSubtitles(
                    client = client,
                    vidBase = vidstuckBase,
                    tmdbId = tmdbId,
                    mediaType = mediaType,
                    isTv = isTv,
                    season = season,
                    episode = episode,
                    title = cleanTitle,
                    year = cleanYear,
                    date = releaseDate
                ).also { fetchedSubsFinal = it }
            }

            fun rawCanonicalKey(link: RawZxcLink): String {
                val canonicalPath = link.url.substringBefore('?')
                val isSignedMirror = canonicalPath.endsWith(".mp4", ignoreCase = true) ||
                    canonicalPath.endsWith(".mkv", ignoreCase = true)
                return if (isSignedMirror) {
                    "$canonicalPath|${link.audioCode}|${link.qualityBadge}"
                } else {
                    link.url
                }
            }

            suspend fun processEnvelope(env: ParsedSourceEnvelope) {
                if (env.subtitles.isNotEmpty()) {
                    discoveredSubs.addAll(env.subtitles)
                }
                val freshLinks = env.links.filter { seenRawKeys.add(rawCanonicalKey(it)) }
                if (freshLinks.isEmpty()) return

                val externalSubs = withTimeoutOrNull(1_200L) { subDef.await() }.orEmpty()
                val envSubsSnapshot = synchronized(discoveredSubs) { discoveredSubs.toList() }
                val combinedSubs = HlsManifestInspectHelper.mergeAndNormalizeSubtitles(
                    env.subtitles,
                    envSubsSnapshot,
                    externalSubs
                )

                val verified = coroutineScope {
                    freshLinks.map { link ->
                        async {
                            verifyAndBuildStreams(
                                client = client,
                                raw = link,
                                title = cleanTitle,
                                zxcBase = zxcBase,
                                vidstuckBase = vidstuckBase,
                                subs = combinedSubs
                            )
                        }
                    }.awaitAll().flatten()
                }
                val sortedBatch = verified.sortedWith(
                    compareByDescending<StreamItem> { if (it.audioLanguages.contains("hi")) 1 else 0 }
                        .thenByDescending { ProviderCloudSupport.qualityRank(it.qualityBadge) }
                        .thenByDescending { if (it.mediaType == StreamMediaType.PROGRESSIVE) 1 else 0 }
                )
                for (item in sortedBatch) {
                    if (seenUrls.add(item.url)) {
                        collected.add(item)
                        onStreamFound(item)
                    }
                }
            }

            val scheduleEnvelope: (ParsedSourceEnvelope) -> Unit = { env ->
                launch { processEnvelope(env) }
            }

            val zxcJob = launch {
                fetchZxcServers(
                    client = client,
                    zxcBase = zxcBase,
                    tmdbId = tmdbId,
                    mediaType = mediaType,
                    season = season,
                    episode = episode,
                    title = cleanTitle,
                    year = cleanYear,
                    date = releaseDate,
                    imdbId = imdbId,
                    onEnvelope = scheduleEnvelope
                )
            }
            val vidJob = launch {
                fetchVidstuckServers(
                    client = client,
                    vidBase = vidstuckBase,
                    tmdbId = tmdbId,
                    mediaType = mediaType,
                    season = season,
                    episode = episode,
                    title = cleanTitle,
                    year = cleanYear,
                    date = releaseDate,
                    imdbId = imdbId,
                    onEnvelope = scheduleEnvelope
                )
            }
            zxcJob.join()
            vidJob.join()
        }

        val finalSubsSnapshot = synchronized(discoveredSubs) { discoveredSubs.toList() }
        val mergedFinalSubs = HlsManifestInspectHelper.mergeAndNormalizeSubtitles(
            finalSubsSnapshot,
            fetchedSubsFinal
        )
        val emitted = synchronized(collected) { collected.toList() }
            .map { item ->
                if (mergedFinalSubs.size > item.subtitles.size) {
                    item.copy(
                        subtitles = HlsManifestInspectHelper.mergeAndNormalizeSubtitles(
                            item.subtitles,
                            mergedFinalSubs
                        )
                    )
                } else {
                    item
                }
            }
            .sortedWith(
                compareByDescending<StreamItem> { if (it.audioLanguages.contains("hi")) 1 else 0 }
                    .thenByDescending { ProviderCloudSupport.qualityRank(it.qualityBadge) }
                    .thenByDescending { if (it.mediaType == StreamMediaType.PROGRESSIVE) 1 else 0 }
            )
        if (emitted.isNotEmpty()) {
            Log.i(TAG, "Resolved ${emitted.size} playable stream(s) for tmdb=$tmdbId")
        }
        emitted
    }

    private suspend fun fetchZxcServers(
        client: OkHttpClient,
        zxcBase: String,
        tmdbId: Int,
        mediaType: String,
        season: Int,
        episode: Int,
        title: String,
        year: String,
        date: String,
        imdbId: String?,
        onEnvelope: (ParsedSourceEnvelope) -> Unit = {}
    ): List<ParsedSourceEnvelope> = coroutineScope {
        val hdrs = mapOf(
            "Referer" to "$zxcBase/player/$mediaType/$tmdbId",
            "Origin" to zxcBase
        )

        suspend fun queryOne(srv: String, dubCode: String? = null, dubLabel: String? = null): ParsedSourceEnvelope? {
            val fTokenObj = JsonObject().apply {
                addProperty("id", tmdbId.toString())
                addProperty("media_type", mediaType)
                addProperty("path", srv)
                if (mediaType == "tv") {
                    addProperty("season", season.coerceAtLeast(1))
                    addProperty("episode", episode.coerceAtLeast(1))
                }
            }
            val gayBody = JsonObject().apply {
                addProperty(ZXC_F_ID, tmdbId.toString())
                addProperty(ZXC_F_MEDIA_TYPE, mediaType)
                addProperty(ZXC_F_PATH, srv)
                addProperty(ZXC_F_TOKEN, cryptoJsEncrypt(fTokenObj.toString(), CRYPTO_PASSPHRASE))
                if (mediaType == "tv") {
                    addProperty(ZXC_F_SEASON, season.coerceAtLeast(1))
                    addProperty(ZXC_F_EPISODE, episode.coerceAtLeast(1))
                }
            }
            val r1 = HlsManifestInspectHelper.executeHttp(
                client = client,
                url = "$zxcBase/backend_/gay",
                headers = hdrs,
                timeoutMs = 5_000L,
                method = "POST",
                jsonBody = gayBody.toString()
            ) ?: return null
            if (r1.code !in 200..299 || r1.body.isBlank()) return null
            val gJson = runCatching { JsonParser.parseString(r1.body).asJsonObject }.getOrNull() ?: return null
            val ts = gJson.stringOrNull("ts") ?: gJson.get("ts")?.takeIf { it.isJsonPrimitive }?.asString ?: return null
            val token = gJson.stringOrNull("token") ?: return null

            val q = StringBuilder()
                .append(ZXC_F_ID).append('=').append(tmdbId)
                .append('&').append(ZXC_F_PATH).append('=').append(URLEncoder.encode(srv, "UTF-8"))
                .append('&').append(ZXC_F_MEDIA_TYPE).append('=').append(mediaType)
                .append('&').append(ZXC_F_TS).append('=').append(URLEncoder.encode(ts, "UTF-8"))
                .append('&').append(ZXC_F_SRV_TOKEN).append('=').append(URLEncoder.encode(token, "UTF-8"))
                .append('&').append(ZXC_F_TITLE).append('=').append(URLEncoder.encode(title, "UTF-8"))
                .append('&').append(ZXC_F_YEAR).append('=').append(URLEncoder.encode(year, "UTF-8"))
                .append('&').append(ZXC_F_DATE).append('=').append(URLEncoder.encode(date, "UTF-8"))
            if (!imdbId.isNullOrBlank()) {
                q.append('&').append(ZXC_F_IMDB).append('=').append(URLEncoder.encode(imdbId, "UTF-8"))
            }
            if (mediaType == "tv") {
                q.append('&').append(ZXC_F_SEASON).append('=').append(season.coerceAtLeast(1))
                q.append('&').append(ZXC_F_EPISODE).append('=').append(episode.coerceAtLeast(1))
            }
            if (!dubCode.isNullOrBlank()) {
                q.append("&dubCode=").append(URLEncoder.encode(dubCode, "UTF-8"))
                q.append("&dubType=0")
            }

            val r2 = HlsManifestInspectHelper.executeHttp(
                client = client,
                url = "$zxcBase/backend_/sources/$srv?$q",
                headers = hdrs,
                timeoutMs = 6_000L
            ) ?: return null
            if (r2.code !in 200..299 || r2.body.isBlank()) return null
            return parseSourcesEnvelope(
                rawJson = r2.body,
                serverKey = srv,
                backendHost = zxcBase,
                decryptKey = CRYPTO_PASSPHRASE,
                forcedAudioCode = dubCode,
                forcedAudioLabel = dubLabel
            )
        }

        val primaries = ZXC_SERVERS.map { srv ->
            async { queryOne(srv)?.also(onEnvelope) }
        }.awaitAll().filterNotNull()

        // Follow up on up to 2 high-value audio dubs (Hindi/English/Tamil/Telugu) from Orion/Atlas
        val dubTargets = LinkedHashMap<String, Pair<String, DubOption>>()
        for (env in primaries) {
            val srvName = env.links.firstOrNull()?.serverKey ?: continue
            for (dub in env.dubs) {
                if (dub.isOriginal) continue
                val normCode = AudioLanguageDetector.normalizeLanguageCode(dub.code)
                if (normCode in PREFERRED_DUB_PRIORITY && !dubTargets.containsKey(normCode)) {
                    dubTargets[normCode] = srvName to dub
                }
            }
        }
        val orderedDubs = PREFERRED_DUB_PRIORITY.mapNotNull { dubTargets[it] }.take(2)
        val extraDubs = orderedDubs.map { (srvName, dub) ->
            async {
                val norm = AudioLanguageDetector.normalizeLanguageCode(dub.code)
                queryOne(srvName, dub.code, AudioLanguageDetector.getDisplayLanguage(norm))?.also(onEnvelope)
            }
        }.awaitAll().filterNotNull()

        primaries + extraDubs
    }

    private suspend fun fetchVidstuckServers(
        client: OkHttpClient,
        vidBase: String,
        tmdbId: Int,
        mediaType: String,
        season: Int,
        episode: Int,
        title: String,
        year: String,
        date: String,
        imdbId: String?,
        onEnvelope: (ParsedSourceEnvelope) -> Unit = {}
    ): List<ParsedSourceEnvelope> = coroutineScope {
        val hdrs = mapOf(
            "Referer" to "$vidBase/embed/$mediaType/$tmdbId",
            "Origin" to vidBase
        )
        val serverHdrs = hdrs + mapOf(
            "x-media-origin" to VIDSTUCK_MEDIA_ORIGIN_HEADER,
            "x-player-source" to VIDSTUCK_PLAYER_SOURCE_HEADER
        )

        VIDSTUCK_SERVERS.map { srv ->
            async {
                val fTokenObj = JsonObject().apply {
                    addProperty("id", tmdbId.toString())
                    addProperty("media_type", mediaType)
                    addProperty("path", srv)
                    if (mediaType == "tv") {
                        addProperty("season", season.coerceAtLeast(1))
                        addProperty("episode", episode.coerceAtLeast(1))
                    }
                }
                val body = JsonObject().apply {
                    addProperty(VID_F_ID, tmdbId.toString())
                    addProperty(VID_F_MEDIA_TYPE, mediaType)
                    addProperty(VID_F_PATH, srv)
                    addProperty(VIDSTUCK_BODY_TOKEN_KEY, cryptoJsEncrypt(fTokenObj.toString(), CRYPTO_PASSPHRASE))
                    if (mediaType == "tv") {
                        addProperty(VID_F_SEASON, season.coerceAtLeast(1))
                        addProperty(VID_F_EPISODE, episode.coerceAtLeast(1))
                    }
                }
                val r1 = HlsManifestInspectHelper.executeHttp(
                    client = client,
                    url = "$vidBase$VIDSTUCK_TOKEN_PATH",
                    headers = hdrs,
                    timeoutMs = 5_000L,
                    method = "POST",
                    jsonBody = body.toString()
                ) ?: return@async null
                if (r1.code !in 200..299 || r1.body.isBlank()) return@async null
                val gJson = runCatching { JsonParser.parseString(r1.body).asJsonObject }.getOrNull() ?: return@async null
                val ts = gJson.stringOrNull("ts") ?: gJson.get("ts")?.takeIf { it.isJsonPrimitive }?.asString ?: return@async null
                val token = gJson.stringOrNull("token") ?: return@async null
                val sessionId = gJson.stringOrNull("sessionId") ?: ""

                val q = StringBuilder()
                    .append(VID_F_ID).append('=').append(tmdbId)
                    .append('&').append(VID_F_PATH).append('=').append(URLEncoder.encode(srv, "UTF-8"))
                    .append('&').append(VID_F_MEDIA_TYPE).append('=').append(mediaType)
                    .append('&').append(VID_F_TS).append('=').append(URLEncoder.encode(ts, "UTF-8"))
                    .append('&').append(VID_F_TOKEN).append('=').append(URLEncoder.encode(token, "UTF-8"))
                    .append('&').append(VID_F_TITLE).append('=').append(URLEncoder.encode(title, "UTF-8"))
                    .append('&').append(VID_F_YEAR).append('=').append(URLEncoder.encode(year, "UTF-8"))
                    .append('&').append(VID_F_DATE).append('=').append(URLEncoder.encode(date, "UTF-8"))
                if (sessionId.isNotBlank()) {
                    q.append("&sessionId=").append(URLEncoder.encode(sessionId, "UTF-8"))
                }
                if (!imdbId.isNullOrBlank()) {
                    q.append('&').append(VID_F_IMDB).append('=').append(URLEncoder.encode(imdbId, "UTF-8"))
                }
                if (mediaType == "tv") {
                    q.append('&').append(VID_F_SEASON).append('=').append(season.coerceAtLeast(1))
                    q.append('&').append(VID_F_EPISODE).append('=').append(episode.coerceAtLeast(1))
                }

                val r2 = HlsManifestInspectHelper.executeHttp(
                    client = client,
                    url = "$vidBase/backend/servers/$srv?$q",
                    headers = serverHdrs,
                    timeoutMs = 6_000L
                ) ?: return@async null
                if (r2.code !in 200..299 || r2.body.isBlank()) return@async null
                parseSourcesEnvelope(
                    rawJson = r2.body,
                    serverKey = srv,
                    backendHost = vidBase,
                    decryptKey = VIDSTUCK_RESPONSE_KEY
                )?.also(onEnvelope)
            }
        }.awaitAll().filterNotNull()
    }

    private suspend fun fetchVidstuckAndVdrkSubtitles(
        client: OkHttpClient,
        vidBase: String,
        tmdbId: Int,
        mediaType: String,
        isTv: Boolean,
        season: Int,
        episode: Int,
        title: String,
        year: String,
        date: String
    ): List<SubtitleItem> {
        val hdrs = mapOf(
            "Referer" to "$vidBase/embed/$mediaType/$tmdbId",
            "Origin" to vidBase
        )
        val vidSubs = runCatching {
            val fTokenObj = JsonObject().apply {
                addProperty("id", tmdbId.toString())
                addProperty("media_type", mediaType)
                addProperty("path", "subtitle")
                if (isTv) {
                    addProperty("season", season.coerceAtLeast(1))
                    addProperty("episode", episode.coerceAtLeast(1))
                }
            }
            val body = JsonObject().apply {
                addProperty(VID_F_ID, tmdbId.toString())
                addProperty(VID_F_MEDIA_TYPE, mediaType)
                addProperty(VID_F_PATH, "subtitle")
                addProperty(VIDSTUCK_BODY_TOKEN_KEY, cryptoJsEncrypt(fTokenObj.toString(), CRYPTO_PASSPHRASE))
                if (isTv) {
                    addProperty(VID_F_SEASON, season.coerceAtLeast(1))
                    addProperty(VID_F_EPISODE, episode.coerceAtLeast(1))
                }
            }
            val r1 = HlsManifestInspectHelper.executeHttp(
                client = client,
                url = "$vidBase$VIDSTUCK_TOKEN_PATH",
                headers = hdrs,
                timeoutMs = 4_000L,
                method = "POST",
                jsonBody = body.toString()
            ) ?: return@runCatching emptyList()
            if (r1.code !in 200..299 || r1.body.isBlank()) return@runCatching emptyList()
            val gJson = JsonParser.parseString(r1.body).asJsonObject
            val ts = gJson.stringOrNull("ts") ?: gJson.get("ts")?.takeIf { it.isJsonPrimitive }?.asString ?: return@runCatching emptyList()
            val token = gJson.stringOrNull("token") ?: return@runCatching emptyList()
            val q = StringBuilder()
                .append(VID_F_ID).append('=').append(tmdbId)
                .append('&').append(VID_F_MEDIA_TYPE).append('=').append(mediaType)
                .append('&').append(VID_F_PATH).append("=subtitle")
                .append('&').append(VID_F_TS).append('=').append(URLEncoder.encode(ts, "UTF-8"))
                .append('&').append(VID_F_TOKEN).append('=').append(URLEncoder.encode(token, "UTF-8"))
                .append('&').append(VID_F_TITLE).append('=').append(URLEncoder.encode(title, "UTF-8"))
                .append('&').append(VID_F_YEAR).append('=').append(URLEncoder.encode(year, "UTF-8"))
                .append('&').append(VID_F_DATE).append('=').append(URLEncoder.encode(date, "UTF-8"))
            if (isTv) {
                q.append('&').append(VID_F_SEASON).append('=').append(season.coerceAtLeast(1))
                q.append('&').append(VID_F_EPISODE).append('=').append(episode.coerceAtLeast(1))
            }
            val r2 = HlsManifestInspectHelper.executeHttp(client, "$vidBase/backend/subtitle?$q", hdrs, timeoutMs = 4_000L)
                ?: return@runCatching emptyList()
            if (r2.code !in 200..299 || r2.body.isBlank()) return@runCatching emptyList()
            val obj = JsonParser.parseString(r2.body).asJsonObject
            val list = ArrayList<SubtitleItem>()
            collectCaptionsArray(obj.get("captions") ?: obj.get("subtitles"), list)
            list.distinctBy { it.url }
        }.getOrDefault(emptyList())

        if (vidSubs.isNotEmpty()) return vidSubs

        val vdrkBase = ProviderCloudSupport.getDynamicUrl("fmovies_sub_vdrk", DEFAULT_SUB_VDRK_URL, client).trimEnd('/')
        val vdrkUrl = if (isTv) "$vdrkBase/tv/$tmdbId/${season.coerceAtLeast(1)}/${episode.coerceAtLeast(1)}" else "$vdrkBase/movie/$tmdbId"
        val vdrkRes = HlsManifestInspectHelper.executeHttp(client, vdrkUrl, timeoutMs = 2_500L)
        return if (vdrkRes != null && vdrkRes.code in 200..299 && vdrkRes.body.isNotBlank()) {
            FMoviesProvider.parseVdrkSubtitles(vdrkRes.body)
        } else {
            emptyList()
        }
    }

    internal fun buildMediaHeaders(streamUrl: String, fallbackOrigin: String): Map<String, String> {
        val lower = streamUrl.lowercase(Locale.US)
        return when {
            lower.contains("hakunaymatata.com") -> emptyMap() // Referer triggers 429 on this CDN
            lower.contains("vidstuck.cc") -> mapOf(
                "Referer" to "$DEFAULT_VIDSTUCK_BASE_URL/",
                "Origin" to DEFAULT_VIDSTUCK_BASE_URL
            )
            else -> mapOf(
                "Referer" to "${fallbackOrigin.trimEnd('/')}/",
                "Origin" to fallbackOrigin.trimEnd('/')
            )
        }
    }

    private suspend fun verifyAndBuildStreams(
        client: OkHttpClient,
        raw: RawZxcLink,
        title: String,
        zxcBase: String,
        vidstuckBase: String,
        subs: List<SubtitleItem>
    ): List<StreamItem> {
        val mediaHeaders = buildMediaHeaders(
            streamUrl = raw.url,
            fallbackOrigin = if (raw.backendHost.contains("vidstuck")) vidstuckBase else zxcBase
        )
        val srvDisplay = raw.serverKey.replaceFirstChar { it.titlecase(Locale.US) }
        val serverName = if (raw.audioLabel != "Original Audio" && raw.audioLabel != "English") {
            "ZxcStream $srvDisplay (${raw.audioLabel})"
        } else {
            "ZxcStream $srvDisplay"
        }

        if (raw.mediaType == "dash" || raw.url.contains(".mpd", ignoreCase = true)) {
            if (!HlsManifestInspectHelper.probeProgressivePlayable(client, raw.url, mediaHeaders)) {
                return emptyList()
            }
            return listOf(
                StreamItem(
                    url = raw.url,
                    headers = mediaHeaders,
                    mediaType = StreamMediaType.DASH,
                    mimeType = MimeTypes.APPLICATION_MPD,
                    title = title,
                    subtitles = subs,
                    providerId = PROVIDER_ID,
                    providerName = PROVIDER_NAME,
                    serverName = serverName,
                    qualityBadge = raw.qualityBadge,
                    audioInfo = raw.audioLabel,
                    audioLanguages = listOf(raw.audioCode),
                    isMultiAudio = false,
                    isDirectFile = false,
                    stripDefaultReferer = true
                )
            )
        }

        val isHls = raw.mediaType == "hls" || raw.url.contains(".m3u8", ignoreCase = true) || raw.url.contains("/edge?")
        if (isHls) {
            val manifest = HlsManifestInspectHelper.probeHlsStreamPlayable(
                client = client,
                streamUrl = raw.url,
                headers = mediaHeaders,
                allowWrappedImageContentType = false
            ) ?: return emptyList()

            val subsMerged = HlsManifestInspectHelper.mergeAndNormalizeSubtitles(
                manifest.embeddedSubtitles,
                subs
            )
            val audioLangs = (listOf(raw.audioCode) + manifest.audioLanguages).distinct()
            val isMulti = audioLangs.size > 1
            val audioInfo = if (isMulti) {
                AudioLanguageDetector.buildAudioBadge(audioLangs, raw.audioLabel)
            } else {
                raw.audioLabel
            }

            if (manifest.isMaster && !manifest.hasSeparateAudioMedia && manifest.variants.size > 1) {
                return manifest.variants.distinctBy { it.qualityLabel }.map { variant ->
                    StreamItem(
                        url = variant.playlistUrl,
                        headers = mediaHeaders,
                        mediaType = StreamMediaType.HLS,
                        mimeType = MimeTypes.APPLICATION_M3U8,
                        title = title,
                        subtitles = subsMerged,
                        providerId = PROVIDER_ID,
                        providerName = PROVIDER_NAME,
                        serverName = serverName,
                        qualityBadge = variant.qualityLabel,
                        audioInfo = audioInfo,
                        audioLanguages = audioLangs,
                        isMultiAudio = isMulti,
                        isDirectFile = false,
                        stripDefaultReferer = true
                    )
                }
            }

            val bestQuality = manifest.variants.firstOrNull()?.qualityLabel
                ?.takeUnless { it.equals("Auto", ignoreCase = true) }
                ?: raw.qualityBadge

            return listOf(
                StreamItem(
                    url = raw.url,
                    headers = mediaHeaders,
                    mediaType = StreamMediaType.HLS,
                    mimeType = MimeTypes.APPLICATION_M3U8,
                    title = title,
                    subtitles = subsMerged,
                    providerId = PROVIDER_ID,
                    providerName = PROVIDER_NAME,
                    serverName = serverName,
                    qualityBadge = bestQuality,
                    audioInfo = audioInfo,
                    audioLanguages = audioLangs,
                    isMultiAudio = isMulti,
                    isDirectFile = false,
                    stripDefaultReferer = true
                )
            )
        }

        if (!HlsManifestInspectHelper.probeProgressivePlayable(client, raw.url, mediaHeaders)) {
            return emptyList()
        }
        return listOf(
            StreamItem(
                url = raw.url,
                headers = mediaHeaders,
                mediaType = StreamMediaType.PROGRESSIVE,
                mimeType = MimeTypes.VIDEO_MP4,
                title = title,
                subtitles = subs,
                providerId = PROVIDER_ID,
                providerName = PROVIDER_NAME,
                serverName = serverName,
                qualityBadge = raw.qualityBadge,
                audioInfo = raw.audioLabel,
                audioLanguages = listOf(raw.audioCode),
                isMultiAudio = false,
                isDirectFile = true,
                stripDefaultReferer = true
            )
        )
    }

    private fun JsonObject.stringOrNull(key: String): String? {
        val el = get(key) ?: return null
        if (!el.isJsonPrimitive) return null
        return el.asString?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun JsonObject.intOrNull(key: String): Int? {
        val el = get(key) ?: return null
        if (!el.isJsonPrimitive) return null
        return runCatching { el.asInt }.getOrNull()
    }
}
