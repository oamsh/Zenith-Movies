package com.oam.zenithmovies.data.provider

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cryptographic helper for MovieBox Web's Play V2 protocol (`/wefeed-h5api-bff/play/crypto/session`
 * + `/wefeed-h5api-bff/subject/play/v2`).
 *
 * Uses standard JCA P-256 ECDH, RFC 5869 HKDF-SHA256, canonical HMAC-SHA256 request signing,
 * and AES-256-GCM payload decryption without Android-version-gated Base64 APIs.
 */
internal object MovieBoxPlayV2Crypto {

    private const val SIGN_PREFIX = "wefeed-play-sign-v1"
    private const val CURVE_NAME = "secp256r1"
    private const val SIGN_VERSION = "1"
    private const val B64_URL_ALPHABET =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    private val secureRandom = SecureRandom()

    data class ClientKeyPair(
        val publicKeyUncompressed: ByteArray,
        val keyPair: java.security.KeyPair
    ) {
        val publicKeyBase64Url: String get() = b64UrlEncode(publicKeyUncompressed)
    }

    data class DerivedSession(
        val kid: String,
        val site: String,
        val aesKey: ByteArray,
        val signKey: ByteArray,
        val serverTimeSec: Long,
        val createdAtMs: Long,
        val expiresAtSec: Long
    ) {
        fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean {
            if (expiresAtSec > 0L) {
                val approxServerNowSec = currentTimestampSec(nowMs)
                // Refresh slightly before server expiry window
                return approxServerNowSec >= (expiresAtSec - 30L)
            }
            return (nowMs - createdAtMs) > 20 * 60 * 1000L
        }

        fun currentTimestampSec(nowMs: Long = System.currentTimeMillis()): Long {
            val elapsedSec = ((nowMs - createdAtMs).coerceAtLeast(0L)) / 1000L
            return serverTimeSec + elapsedSec
        }
    }

    fun generateClientKeyPair(): ClientKeyPair {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec(CURVE_NAME), secureRandom)
        val kp = kpg.generateKeyPair()
        val pub = kp.public as ECPublicKey
        val point = pub.w
        val uncompressed = ByteArray(65).apply {
            this[0] = 0x04
            System.arraycopy(toFixed32Unsigned(point.affineX), 0, this, 1, 32)
            System.arraycopy(toFixed32Unsigned(point.affineY), 0, this, 33, 32)
        }
        return ClientKeyPair(uncompressed, kp)
    }

    fun deriveSession(
        clientKeyPair: ClientKeyPair,
        cryptoObj: JsonObject,
        nowMs: Long = System.currentTimeMillis()
    ): DerivedSession {
        val kid = cryptoObj.get("kid")?.asString.orEmpty()
        val site = cryptoObj.get("site")?.asString.orEmpty()
        val serverPubB64 = cryptoObj.get("server_public_key")?.asString.orEmpty()
        val saltB64 = cryptoObj.get("salt")?.asString.orEmpty()
        val serverTimeSec = cryptoObj.get("server_time")?.asLong ?: (nowMs / 1000L)
        val expiresAtSec = cryptoObj.get("expires_at")?.asLong ?: 0L

        require(kid.isNotBlank() && site.isNotBlank() && serverPubB64.isNotBlank() && saltB64.isNotBlank()) {
            "Incomplete MovieBox crypto session payload"
        }

        val serverPubBytes = b64UrlDecode(serverPubB64)
        require(serverPubBytes.size == 65 && serverPubBytes[0] == 0x04.toByte()) {
            "Invalid server_public_key length=${serverPubBytes.size}"
        }

        val x = BigInteger(1, serverPubBytes.copyOfRange(1, 33))
        val y = BigInteger(1, serverPubBytes.copyOfRange(33, 65))
        val ecSpec = (clientKeyPair.keyPair.public as ECPublicKey).params
        val serverPublicKey = KeyFactory.getInstance("EC")
            .generatePublic(ECPublicKeySpec(ECPoint(x, y), ecSpec))

        val ka = KeyAgreement.getInstance("ECDH")
        ka.init(clientKeyPair.keyPair.private)
        ka.doPhase(serverPublicKey, true)
        val sharedSecret = normalizeSharedSecret32(ka.generateSecret())

        val salt = b64UrlDecode(saltB64)
        val aesInfo = JsonArray().apply { add("wefeed-play"); add(1); add(kid); add(site) }
            .toString().toByteArray(StandardCharsets.UTF_8)
        val signInfo = JsonArray().apply { add("wefeed-play-sign"); add(1); add(kid); add(site) }
            .toString().toByteArray(StandardCharsets.UTF_8)

        return DerivedSession(
            kid = kid,
            site = site,
            aesKey = hkdfSha256(sharedSecret, salt, aesInfo, 32),
            signKey = hkdfSha256(sharedSecret, salt, signInfo, 32),
            serverTimeSec = serverTimeSec,
            createdAtMs = nowMs,
            expiresAtSec = expiresAtSec
        )
    }

    fun generateRequestId(): String {
        val bytes = ByteArray(16)
        secureRandom.nextBytes(bytes)
        return b64UrlEncode(bytes)
    }

    private const val FINGERPRINT_HEADER = "X-Play-Fingerprint"
    private const val FINGERPRINT_PAGE_ID = "ssr-movieboxId"
    private const val DEFAULT_FINGERPRINT_URL = "https://officialmoviebox.com/"

    private val fingerprintGson by lazy {
        com.google.gson.GsonBuilder().disableHtmlEscaping().create()
    }

    /**
     * Builds the `X-Play-Fingerprint` header expected by MovieBox Play V2 endpoints.
     * Reports only signals available on this runtime and marks unsupported browser signals `"u"`.
     */
    fun buildPlayFingerprint(
        pageUrl: String = ProviderCloudSupport.getDynamicUrl("moviebox", DEFAULT_FINGERPRINT_URL).trimEnd('/') + "/"
    ): String {
        val d = JsonObject()
        val e = JsonObject()

        fun record(key: String, getter: () -> Any?) {
            try {
                when (val value = getter()) {
                    null -> e.addProperty(key, "u")
                    is String -> if (value.isEmpty()) e.addProperty(key, "u") else d.addProperty(key, value)
                    is Number -> d.addProperty(key, value)
                    is Boolean -> d.addProperty(key, value)
                    is com.google.gson.JsonElement -> d.add(key, value)
                    else -> d.addProperty(key, value.toString())
                }
            } catch (_: Exception) {
                e.addProperty(key, "e")
            }
        }

        record("c") { null } // canvas hash: not collected
        record("g") { null } // WebGL renderer: not collected
        record("h") { Runtime.getRuntime().availableProcessors().takeIf { it > 0 } }
        record("m") { null } // deviceMemory: not collected
        record("s") { null } // screen dimensions: not collected
        record("t") { java.util.TimeZone.getDefault().id.takeIf { it.isNotBlank() } }
        record("l") {
            java.util.Locale.getDefault().toLanguageTag()
                .takeIf { it.isNotBlank() && it != "und" }
                ?.let { tag -> com.google.gson.JsonArray().apply { add(tag) } }
        }
        record("a") { null } // UA client hints: not collected
        record("p") { null } // navigator.platform: not collected
        record("w") { null } // navigator.webdriver: not collected

        val payload = JsonObject().apply {
            addProperty("v", 1)
            add("d", d)
            if (e.size() > 0) {
                add("e", e)
            }
            addProperty("url", pageUrl.ifBlank { DEFAULT_FINGERPRINT_URL })
            addProperty("pId", FINGERPRINT_PAGE_ID)
        }
        return b64UrlEncode(fingerprintGson.toJson(payload).toByteArray(StandardCharsets.UTF_8))
    }

    fun buildSignHeaders(
        session: DerivedSession,
        queryParams: Map<String, String>,
        requestId: String = generateRequestId(),
        timestamp: String = session.currentTimestampSec().toString(),
        pageUrl: String = DEFAULT_FINGERPRINT_URL
    ): Map<String, String> {
        val signInput = buildSignInput(
            queryParams = queryParams,
            keyId = session.kid,
            requestId = requestId,
            version = SIGN_VERSION,
            timestamp = timestamp
        )
        val sigBytes = hmacSha256(session.signKey, signInput)
        return mapOf(
            FINGERPRINT_HEADER to buildPlayFingerprint(pageUrl),
            "X-Play-Key-Id" to session.kid,
            "X-Play-Request-Id" to requestId,
            "X-Play-Sign-Version" to SIGN_VERSION,
            "X-Play-Timestamp" to timestamp,
            "X-Play-Signature" to b64UrlEncode(sigBytes)
        )
    }

    internal fun buildSignInput(
        queryParams: Map<String, String>,
        keyId: String,
        requestId: String,
        version: String,
        timestamp: String
    ): ByteArray {
        val sorted = queryParams.entries.sortedBy { it.key }
        val out = ByteArrayOutputStream()
        out.write(SIGN_PREFIX.toByteArray(StandardCharsets.UTF_8))
        out.write(uint32Be(sorted.size))
        for ((k, v) in sorted) {
            writeChunk(out, k)
            writeChunk(out, v)
        }
        writeChunk(out, keyId)
        writeChunk(out, requestId)
        writeChunk(out, version)
        writeChunk(out, timestamp)
        return out.toByteArray()
    }

    fun decryptPayload(
        session: DerivedSession,
        requestId: String,
        ivBase64Url: String,
        ciphertextBase64Url: String
    ): String {
        val iv = b64UrlDecode(ivBase64Url)
        val ciphertext = b64UrlDecode(ciphertextBase64Url)
        val aad = JsonArray().apply {
            add(1)
            add(session.kid)
            add(session.site)
            add(requestId)
        }.toString().toByteArray(StandardCharsets.UTF_8)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(session.aesKey, "AES"),
            GCMParameterSpec(128, iv)
        )
        cipher.updateAAD(aad)
        val plaintext = cipher.doFinal(ciphertext)
        return String(plaintext, StandardCharsets.UTF_8)
    }

    internal fun hkdfSha256(
        ikm: ByteArray,
        salt: ByteArray,
        info: ByteArray,
        length: Int
    ): ByteArray {
        val prk = hmacSha256(if (salt.isEmpty()) ByteArray(32) else salt, ikm)
        val okm = ByteArray(length)
        var t = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < length) {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(prk, "HmacSHA256"))
            mac.update(t)
            mac.update(info)
            mac.update(counter.toByte())
            t = mac.doFinal()
            val copyLen = minOf(t.size, length - offset)
            System.arraycopy(t, 0, okm, offset, copyLen)
            offset += copyLen
            counter++
        }
        return okm
    }

    internal fun b64UrlEncode(input: ByteArray): String {
        val sb = StringBuilder((input.size * 4 + 2) / 3)
        var i = 0
        while (i < input.size) {
            val b0 = input[i++].toInt() and 0xFF
            val hasB1 = i < input.size
            val b1 = if (hasB1) input[i++].toInt() and 0xFF else 0
            val hasB2 = i < input.size
            val b2 = if (hasB2) input[i++].toInt() and 0xFF else 0

            val triple = (b0 shl 16) or (b1 shl 8) or b2
            sb.append(B64_URL_ALPHABET[(triple ushr 18) and 0x3F])
            sb.append(B64_URL_ALPHABET[(triple ushr 12) and 0x3F])
            if (hasB1) sb.append(B64_URL_ALPHABET[(triple ushr 6) and 0x3F])
            if (hasB2) sb.append(B64_URL_ALPHABET[triple and 0x3F])
        }
        return sb.toString()
    }

    internal fun b64UrlDecode(input: String): ByteArray {
        val clean = input.trim().replace("=", "")
        val out = ByteArrayOutputStream(clean.length * 3 / 4)
        var acc = 0
        var bits = 0
        for (ch in clean) {
            val v = when (ch) {
                in 'A'..'Z' -> ch - 'A'
                in 'a'..'z' -> ch - 'a' + 26
                in '0'..'9' -> ch - '0' + 52
                '-', '+' -> 62
                '_', '/' -> 63
                else -> continue
            }
            acc = (acc shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((acc ushr bits) and 0xFF)
            }
        }
        return out.toByteArray()
    }

    private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    private fun toFixed32Unsigned(value: BigInteger): ByteArray {
        val raw = value.toByteArray()
        val out = ByteArray(32)
        return when {
            raw.size == 32 -> raw
            raw.size > 32 -> {
                System.arraycopy(raw, raw.size - 32, out, 0, 32)
                out
            }
            else -> {
                System.arraycopy(raw, 0, out, 32 - raw.size, raw.size)
                out
            }
        }
    }

    private fun normalizeSharedSecret32(raw: ByteArray): ByteArray {
        if (raw.size == 32) return raw
        val out = ByteArray(32)
        if (raw.size > 32) {
            System.arraycopy(raw, raw.size - 32, out, 0, 32)
        } else {
            System.arraycopy(raw, 0, out, 32 - raw.size, raw.size)
        }
        return out
    }

    private fun uint32Be(value: Int): ByteArray =
        ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(value).array()

    private fun writeChunk(out: ByteArrayOutputStream, text: String) {
        val bytes = text.toByteArray(StandardCharsets.UTF_8)
        out.write(uint32Be(bytes.size))
        out.write(bytes)
    }
}
