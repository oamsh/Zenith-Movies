package com.oam.zenithmovies.data.livetv

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import java.util.Base64

/**
 * Builds standard W3C ClearKey JSON license payloads for Media3 `LocalMediaDrmCallback`.
 * Accepts hex-encoded (32-char / UUID) or base64url-encoded keyId -> key mappings.
 */
object LiveTvClearKeyHelper {
    private val HEX_REGEX = Regex("^[0-9a-fA-F]+$")

    private fun toBase64Url(raw: String): String {
        val cleaned = raw.trim().replace("-", "")
        return if (cleaned.isNotEmpty() && cleaned.length % 2 == 0 && HEX_REGEX.matches(cleaned)) {
            val bytes = ByteArray(cleaned.length / 2)
            var i = 0
            while (i < cleaned.length) {
                bytes[i / 2] = cleaned.substring(i, i + 2).toInt(16).toByte()
                i += 2
            }
            Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        } else {
            raw.trim()
                .replace('+', '-')
                .replace('/', '_')
                .trimEnd('=')
        }
    }

    fun createClearKeyJson(keysMap: Map<String, String>): ByteArray {
        val keysArray = JsonArray()
        for ((kid, key) in keysMap) {
            if (kid.isBlank() || key.isBlank()) continue
            val entry = JsonObject().apply {
                addProperty("kty", "oct")
                addProperty("k", toBase64Url(key))
                addProperty("kid", toBase64Url(kid))
            }
            keysArray.add(entry)
        }
        val root = JsonObject().apply {
            add("keys", keysArray)
            addProperty("type", "temporary")
        }
        return root.toString().toByteArray(Charsets.UTF_8)
    }
}
