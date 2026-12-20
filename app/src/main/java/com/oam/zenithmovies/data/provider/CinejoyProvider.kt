package com.oam.zenithmovies.data.provider

import android.util.Log
import androidx.media3.common.MimeTypes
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
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cinejoy Provider (`cinejoy.pk` / `api2.wing.st`):
 * Direct sealed gateway (ECDH P-256 + HKDF-SHA256 + AES-256-GCM, `lumen-gate-v2`)
 * serving sub-second 4K & 1080p adaptive HLS streams with native captions for movies & series.
 */
object CinejoyProvider {

    private const val TAG = "CinejoyProvider"
    private const val DEFAULT_SITE_BASE = "https://cinejoy.pk"
    private const val DEFAULT_API_BASE = "https://api2.wing.st"
    private const val GATE_KEY_ID = 2
    private const val GATE_VERSION = 2
    private const val GATE_LABEL = "lumen-gate-v2"
    private const val GATE_PUBLIC_KEY_HEX =
        "045c88a0ae33c683a4872590b04b22f4774a4fe1c6ecf74785c74a919a71207ca94f9e6b5a7854c3aa3b44ee46bc444fea694b9f23bcd80f864ecbef48c1ef6e14"

    private data class LaneSpec(val name: String, val isFourK: Boolean)

    private val DEFAULT_LANES = listOf(
        LaneSpec("Light", isFourK = true),
        LaneSpec("Lisbon", isFourK = true),
        LaneSpec("Sirius", isFourK = true),
        LaneSpec("Nebula", isFourK = false),
        LaneSpec("Polaris", isFourK = false)
    )

    private val SAFE_LANE_REGEX = Regex("""^[A-Za-z0-9_-]{1,40}$""")
    private val RANDOM = SecureRandom()

    @Volatile
    internal var extractionOverrideForTest:
        (suspend (tmdbId: Int, title: String, isTv: Boolean, season: Int, episode: Int) -> List<StreamItem>)? = null

    internal fun resetForTest() {
        extractionOverrideForTest = null
    }

    private val client by lazy {
        ProviderCloudSupport.sharedProviderClient.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    private fun siteBase(): String =
        ProviderCloudSupport.getDynamicUrl("cinejoy", DEFAULT_SITE_BASE).trimEnd('/')

    private fun apiBase(): String =
        ProviderCloudSupport.getDynamicUrl("cinejoy_api", DEFAULT_API_BASE).trimEnd('/')

    internal data class GateSession(
        val responseKey: ByteArray,
        val responseAad: ByteArray
    )

    internal fun sealGateRequest(
        payloadBytes: ByteArray,
        gatePublicKeyHex: String = GATE_PUBLIC_KEY_HEX
    ): Pair<ByteArray, GateSession> {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"), RANDOM)
        val ephemeralPair = kpg.generateKeyPair()
        val ecSpec = (ephemeralPair.public as ECPublicKey).params

        val gateBytes = hexToBytes(gatePublicKeyHex)
        val gatePublic = decodeUncompressedP256PublicKey(gateBytes, ecSpec)
        val ephPubBytes = encodeUncompressedP256PublicKey(ephemeralPair.public as ECPublicKey)

        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(ephemeralPair.private)
        agreement.doPhase(gatePublic, true)
        val sharedSecret = agreement.generateSecret()

        val reqKey = hkdfSha256(sharedSecret, ephPubBytes, "$GATE_LABEL|c2s".toByteArray(Charsets.UTF_8), 32)
        val resKey = hkdfSha256(sharedSecret, ephPubBytes, "$GATE_LABEL|s2c".toByteArray(Charsets.UTF_8), 32)

        val nonce = ByteArray(12).also { RANDOM.nextBytes(it) }
        val reqAad = buildGateAad(ephPubBytes, 0x01)
        val resAad = buildGateAad(ephPubBytes, 0x02)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(reqKey, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD(reqAad)
        val encrypted = cipher.doFinal(payloadBytes)

        val body = ByteArray(2 + ephPubBytes.size + nonce.size + encrypted.size)
        body[0] = GATE_KEY_ID.toByte()
        body[1] = GATE_VERSION.toByte()
        System.arraycopy(ephPubBytes, 0, body, 2, ephPubBytes.size)
        System.arraycopy(nonce, 0, body, 2 + ephPubBytes.size, nonce.size)
        System.arraycopy(encrypted, 0, body, 2 + ephPubBytes.size + nonce.size, encrypted.size)

        return body to GateSession(responseKey = resKey, responseAad = resAad)
    }

    internal fun openGateResponse(rawBytes: ByteArray, session: GateSession): String {
        require(rawBytes.size > 28) { "Malformed Cinejoy response (${rawBytes.size} bytes)" }
        val nonce = rawBytes.copyOfRange(0, 12)
        val ciphertext = rawBytes.copyOfRange(12, rawBytes.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(session.responseKey, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD(session.responseAad)
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }

    internal fun parseGateStreamEnvelope(
        jsonText: String,
        laneName: String,
        isFourK: Boolean,
        title: String,
        siteOrigin: String
    ): List<StreamItem> {
        val root = runCatching { JsonParser.parseString(jsonText).asJsonObject }.getOrNull() ?: return emptyList()
        if (root.get("status")?.takeIf { !it.isJsonNull }?.asInt != 200) return emptyList()
        val data = root.getAsJsonObject("data") ?: return emptyList()
        val streamsArr = data.getAsJsonArray("stream") ?: return emptyList()

        val headers = mapOf(
            "User-Agent" to ProviderCloudSupport.DESKTOP_USER_AGENT,
            "Origin" to siteOrigin,
            "Referer" to "$siteOrigin/"
        )
        val out = ArrayList<StreamItem>(streamsArr.size())
        for (el in streamsArr) {
            val obj = el.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val playlist = obj.get("playlist")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            if (!playlist.startsWith("http", true)) continue
            val typeRaw = obj.get("type")?.takeIf { !it.isJsonNull }?.asString.orEmpty().lowercase(Locale.US)
            val isDash = typeRaw == "dash" || playlist.contains(".mpd", true)

            val subs = parseCaptions(obj.getAsJsonArray("captions"))
            val badge = if (isFourK && !playlist.contains("1080p", true)) "4K" else "1080p"

            out.add(
                StreamItem(
                    url = playlist,
                    headers = headers,
                    mediaType = if (isDash) StreamMediaType.DASH else StreamMediaType.HLS,
                    mimeType = if (isDash) MimeTypes.APPLICATION_MPD else MimeTypes.APPLICATION_M3U8,
                    title = title,
                    subtitles = subs,
                    providerId = "cinejoy",
                    providerName = "Cinejoy",
                    serverName = "Cinejoy $laneName",
                    qualityBadge = badge,
                    audioInfo = AudioLanguageDetector.buildAudioBadge(listOf("en"), ""),
                    audioLanguages = listOf("en"),
                    isMultiAudio = false,
                    isDirectFile = false
                )
            )
        }
        return out
    }

    private fun parseCaptions(arr: com.google.gson.JsonArray?): List<SubtitleItem> {
        if (arr == null) return emptyList()
        return arr.mapNotNull { el ->
            val obj = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val url = obj.get("url")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            if (!url.startsWith("http", true)) return@mapNotNull null
            val lang = obj.get("language")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty().ifBlank { "English" }
            val type = obj.get("type")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty().lowercase(Locale.US)
            SubtitleItem(
                url = url,
                language = lang.lowercase(Locale.US).take(16),
                label = lang,
                mimeType = if (type == "srt" || url.contains(".srt", true)) MimeTypes.APPLICATION_SUBRIP else MimeTypes.TEXT_VTT,
                source = SubtitleSource.SERVER
            )
        }.distinctBy { it.url }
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

        val origin = siteBase()
        val api = apiBase()
        val lanes = fetchAvailableLanes(api, origin)
        val kind = if (isTv) "series" else "movie"

        val resolved = coroutineScope {
            lanes.map { lane ->
                async {
                    val items = queryLane(api, origin, lane, kind, tmdbId, isTv, season, episode, title)
                    val verified = items.filter { isHlsMasterReachable(it.url, it.headers) }
                    verified.forEach(onStreamFound)
                    verified
                }
            }.awaitAll().flatten()
        }.distinctBy { it.url }

        if (resolved.isNotEmpty()) {
            Log.i(TAG, "Resolved ${resolved.size} stream(s) for tmdb=$tmdbId from Cinejoy")
        }
        resolved
    }

    private fun fetchAvailableLanes(api: String, origin: String): List<LaneSpec> {
        return runCatching {
            val req = Request.Builder()
                .url("$api/servers")
                .header("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
                .header("Origin", origin)
                .header("Referer", "$origin/")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use DEFAULT_LANES
                val root = JsonParser.parseString(resp.body?.string().orEmpty()).asJsonObject
                val arr = root.getAsJsonArray("servers") ?: return@use DEFAULT_LANES
                val out = arr.mapNotNull { el ->
                    val obj = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                    val name = obj.get("name")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                    val status = obj.get("status")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                    val fourK = obj.get("4k")?.takeIf { !it.isJsonNull }?.asBoolean ?: false
                    if (!SAFE_LANE_REGEX.matches(name)) return@mapNotNull null
                    if (status.isNotBlank() && !status.equals("ok", true)) return@mapNotNull null
                    LaneSpec(name, fourK)
                }.sortedByDescending { it.isFourK }
                out.ifEmpty { DEFAULT_LANES }
            }
        }.getOrDefault(DEFAULT_LANES)
    }

    private fun queryLane(
        api: String,
        origin: String,
        lane: LaneSpec,
        kind: String,
        tmdbId: Int,
        isTv: Boolean,
        season: Int,
        episode: Int,
        title: String
    ): List<StreamItem> {
        return runCatching {
            val inner = JSONObject().put("tmdb", tmdbId.toString()).apply {
                if (isTv) {
                    put("season", season.coerceAtLeast(1).toString())
                    put("episode", episode.coerceAtLeast(1).toString())
                }
            }
            val outer = JSONObject()
                .put("path", "/${lane.name}/$kind")
                .put("payload", inner)
                .toString()
                .toByteArray(Charsets.UTF_8)

            val (sealedBody, session) = sealGateRequest(outer)
            val req = Request.Builder()
                .url("$api/g")
                .post(sealedBody.toRequestBody("application/octet-stream".toMediaType()))
                .header("User-Agent", ProviderCloudSupport.DESKTOP_USER_AGENT)
                .header("Origin", origin)
                .header("Referer", "$origin/")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val raw = resp.body?.bytes() ?: return@use emptyList()
                val decrypted = openGateResponse(raw, session)
                parseGateStreamEnvelope(decrypted, lane.name, lane.isFourK, title, origin)
            }
        }.getOrDefault(emptyList())
    }

    private fun isHlsMasterReachable(url: String, headers: Map<String, String>): Boolean {
        return runCatching {
            val builder = Request.Builder().url(url)
            headers.forEach { (k, v) -> builder.header(k, v) }
            client.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use false
                val text = resp.body?.string().orEmpty()
                text.contains("#EXTM3U")
            }
        }.getOrDefault(false)
    }

    private fun buildGateAad(ephPubBytes: ByteArray, direction: Int): ByteArray {
        val label = GATE_LABEL.toByteArray(Charsets.UTF_8)
        val out = ByteArray(label.size + 3 + ephPubBytes.size)
        System.arraycopy(label, 0, out, 0, label.size)
        out[label.size] = 0x00
        out[label.size + 1] = direction.toByte()
        out[label.size + 2] = GATE_KEY_ID.toByte()
        System.arraycopy(ephPubBytes, 0, out, label.size + 3, ephPubBytes.size)
        return out
    }

    private fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(salt, "HmacSHA256"))
        val prk = mac.doFinal(ikm)
        mac.init(SecretKeySpec(prk, "HmacSHA256"))
        val out = ByteArray(length)
        var t = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < length) {
            mac.reset()
            mac.update(t)
            mac.update(info)
            mac.update(counter.toByte())
            t = mac.doFinal()
            val copy = minOf(t.size, length - offset)
            System.arraycopy(t, 0, out, offset, copy)
            offset += copy
            counter++
        }
        return out
    }

    private fun decodeUncompressedP256PublicKey(raw: ByteArray, ecSpec: java.security.spec.ECParameterSpec): ECPublicKey {
        require(raw.size == 65 && raw[0].toInt() == 0x04) { "Expected 65-byte uncompressed P-256 key" }
        val x = BigInteger(1, raw.copyOfRange(1, 33))
        val y = BigInteger(1, raw.copyOfRange(33, 65))
        return KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(ECPoint(x, y), ecSpec)) as ECPublicKey
    }

    private fun encodeUncompressedP256PublicKey(pub: ECPublicKey): ByteArray {
        val out = ByteArray(65)
        out[0] = 0x04
        copyCoord32(pub.w.affineX, out, 1)
        copyCoord32(pub.w.affineY, out, 33)
        return out
    }

    private fun copyCoord32(value: BigInteger, dest: ByteArray, destOffset: Int) {
        val raw = value.toByteArray()
        if (raw.size >= 32) {
            System.arraycopy(raw, raw.size - 32, dest, destOffset, 32)
        } else {
            System.arraycopy(raw, 0, dest, destOffset + (32 - raw.size), raw.size)
        }
    }

    private fun hexToBytes(hex: String): ByteArray {
        val len = hex.length / 2
        val out = ByteArray(len)
        for (i in 0 until len) {
            out[i] = hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return out
    }
}
