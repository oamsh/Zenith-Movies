package com.oam.zenithmovies.data.provider

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.oam.zenithmovies.core.network.UserAgent
import com.oam.zenithmovies.data.provider.vega.VegaProviderSandbox
import com.oam.zenithmovies.data.repository.StreamingSourceMode
import com.oam.zenithmovies.streaming.engine.StreamFastArbiter
import com.oam.zenithmovies.streaming.model.StreamMediaType
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.math.BigInteger
import java.nio.charset.StandardCharsets
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class RemoteProviderSyncAndOverrideTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Before
    fun setUp() {
        MultiProviderResolver.clearAllEmbedProbeStateForTest()
        RemoteJsProviderRunner.resetForTest()
        RemoteProviderSyncManager.setInstanceForTest(null)
        StreamCacheManager.clear()
    }

    @After
    fun tearDown() {
        MultiProviderResolver.clearAllEmbedProbeStateForTest()
        RemoteJsProviderRunner.resetForTest()
        RemoteProviderSyncManager.setInstanceForTest(null)
        StreamCacheManager.clear()
    }

    private fun sha256Hex(text: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun mockHttpClient(handler: (String) -> Pair<Int, String>): OkHttpClient {
        return OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                val (code, body) = handler(url)
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code == 200) "OK" else "ERR")
                    .body(body.toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            }
            .build()
    }

    @Test
    fun manifestParserValidatesSecurityAndEcdsaSignature() {
        val kpg = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }
        val kp = kpg.generateKeyPair()
        val spkiB64 = Base64.getEncoder().encodeToString(kp.public.encoded)

        val jsSource = "exports.extractStreams = async function() { return []; };"
        val sha = sha256Hex(jsSource)
        val entry = RemoteProviderEntry(
            id = "moviebox_web",
            version = 2,
            mode = "extract",
            modules = listOf(
                RemoteProviderModuleSpec(
                    name = "extract",
                    url = "https://raw.githubusercontent.com/oamsh/Zenith-Movies/master/remote_providers/moviebox_web/extract.js",
                    sha256 = sha
                )
            )
        )
        val sig = Signature.getInstance("SHA256withECDSA").run {
            initSign(kp.private)
            update(RemoteProviderManifestParser.canonicalPayload(entry))
            Base64.getEncoder().encodeToString(sign())
        }

        val validJson = """
            {
              "schemaVersion": 1,
              "minAppVersionCode": 1,
              "providers": [
                {
                  "id": "moviebox_web",
                  "version": 2,
                  "mode": "extract",
                  "signature": "$sig",
                  "modules": [
                    {
                      "name": "extract",
                      "url": "https://raw.githubusercontent.com/oamsh/Zenith-Movies/master/remote_providers/moviebox_web/extract.js",
                      "sha256": "$sha"
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val validRes = RemoteProviderManifestParser.parseAndValidate(
            rawJson = validJson,
            installedVersionCode = 11,
            signingPublicKeySpkiBase64 = spkiB64,
            requireSignature = true
        )
        assertTrue(validRes is RemoteProvidersParseResult.Valid)
        val parsed = (validRes as RemoteProvidersParseResult.Valid).manifest
        assertEquals(1, parsed.providers.size)
        assertEquals("moviebox_web", parsed.providers[0].id)

        // Tampered sha must fail ECDSA signature check
        val tamperedJson = validJson.replace(sha, "0".repeat(64))
        val tamperedRes = RemoteProviderManifestParser.parseAndValidate(
            rawJson = tamperedJson,
            installedVersionCode = 11,
            signingPublicKeySpkiBase64 = spkiB64,
            requireSignature = true
        )
        assertTrue(tamperedRes is RemoteProvidersParseResult.Invalid)

        // Path traversal / non-HTTPS must fail validation
        val badIdJson = """
            {
              "schemaVersion": 1,
              "providers": [
                {
                  "id": "../evil",
                  "version": 1,
                  "modules": [
                    { "name": "extract", "url": "http://insecure.example/x.js", "sha256": "$sha" }
                  ]
                }
              ]
            }
        """.trimIndent()
        val badIdRes = RemoteProviderManifestParser.parseAndValidate(badIdJson, installedVersionCode = 11)
        assertTrue(badIdRes is RemoteProvidersParseResult.Invalid)
    }

    @Test
    fun syncManagerCommitsAtomicallyDetectsTamperingPreservesPreviousOnFailureAndCleansRemoved() = runBlocking {
        val filesRoot = tempFolder.newFolder("files")
        val jsV1 = "exports.extractStreams = async () => [{ url: 'https://cdn.example/v1.mp4' }];"
        val shaV1 = sha256Hex(jsV1)
        val jsV2 = "exports.extractStreams = async () => [{ url: 'https://cdn.example/v2.mp4' }];"
        val shaV2Expected = sha256Hex(jsV2)

        val manifestUrl = "https://raw.githubusercontent.com/oamsh/Zenith-Movies/master/providers-manifest.json"
        val jsUrlV1 = "https://raw.githubusercontent.com/oamsh/Zenith-Movies/master/remote_providers/freekz/extract_v1.js"
        val jsUrlV2 = "https://raw.githubusercontent.com/oamsh/Zenith-Movies/master/remote_providers/freekz/extract_v2.js"

        var currentManifest = """
            {
              "schemaVersion": 1,
              "providers": [
                {
                  "id": "freekz",
                  "version": 1,
                  "mode": "extract",
                  "modules": [
                    { "name": "extract", "url": "$jsUrlV1", "sha256": "$shaV1" }
                  ]
                }
              ]
            }
        """.trimIndent()
        var corruptV2Download = false
        val manifestFetches = AtomicInteger(0)

        val client = mockHttpClient { url ->
            when (url) {
                manifestUrl -> {
                    manifestFetches.incrementAndGet()
                    200 to currentManifest
                }
                jsUrlV1 -> 200 to jsV1
                jsUrlV2 -> 200 to if (corruptV2Download) "CORRUPTED_BYTES" else jsV2
                else -> 404 to ""
            }
        }

        val prefs = InMemoryPrefs()
        val mgr = RemoteProviderSyncManager(
            filesRoot = filesRoot,
            prefs = prefs,
            httpClient = client,
            manifestUrlProvider = { manifestUrl },
            installedVersionCode = 11
        )
        RemoteProviderSyncManager.setInstanceForTest(mgr)

        // 1. Initial sync commits v1 cleanly
        val firstSummary = mgr.syncProviders(force = true)
        assertEquals(listOf("freekz"), firstSummary.updatedProviders)
        assertEquals(listOf("Freekz StreamHub"), firstSummary.updatedDisplayNames)
        assertEquals(
            "MovieBox Web Updated",
            RemoteProviderSyncManager.formatUpdatedBannerText(listOf("MovieBox Web"))
        )
        assertEquals(
            "MovieBox Web, Freekz StreamHub Updated",
            RemoteProviderSyncManager.formatUpdatedBannerText(listOf("MovieBox Web", "Freekz StreamHub"))
        )
        assertTrue(firstSummary.failedProviders.isEmpty())
        assertTrue(RemoteProviderSyncManager.hasOverrideModule("freekz", "extract"))
        assertEquals(jsV1, RemoteProviderSyncManager.readOverrideModule("freekz", "extract"))

        // 2. Non-forced sync within cooldown skips network
        mgr.syncProviders(force = false)
        assertEquals(1, manifestFetches.get())

        // 3. Failed v2 download (SHA-256 mismatch) preserves v1 atomically
        corruptV2Download = true
        currentManifest = """
            {
              "schemaVersion": 1,
              "providers": [
                {
                  "id": "freekz",
                  "version": 2,
                  "mode": "extract",
                  "modules": [
                    { "name": "extract", "url": "$jsUrlV2", "sha256": "$shaV2Expected" }
                  ]
                }
              ]
            }
        """.trimIndent()
        val failedSummary = mgr.syncProviders(force = true)
        assertEquals(listOf("freekz"), failedSummary.failedProviders)
        assertEquals(jsV1, RemoteProviderSyncManager.readOverrideModule("freekz", "extract"))

        // 4. On-disk tampering is rejected immediately at read time
        val onDiskFile = File(filesRoot, "remote_providers/freekz/extract.js")
        onDiskFile.writeText("evil()")
        assertNull(RemoteProviderSyncManager.readOverrideModule("freekz", "extract"))
        assertFalse(RemoteProviderSyncManager.hasOverrideModule("freekz", "extract"))

        // 5. Removing provider from manifest cleans up local directory
        currentManifest = """{"schemaVersion": 1, "providers": []}"""
        val cleanupSummary = mgr.syncProviders(force = true)
        assertEquals(listOf("freekz"), cleanupSummary.removedProviders)
        assertFalse(File(filesRoot, "remote_providers/freekz").exists())
    }

    @Test
    fun sandboxHostCryptoSupportsMd5ShaHmacAesAndEcdhHkdf() {
        val md5Res = VegaProviderSandbox.executeCryptoRpcForTest(
            JsonObject().apply {
                addProperty("method", "md5")
                addProperty("data", "hello zenith")
                addProperty("outputEncoding", "hex")
            }
        ).asString
        val expectedMd5 = MessageDigest.getInstance("MD5")
            .digest("hello zenith".toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        assertEquals(expectedMd5, md5Res)

        val hmacRes = VegaProviderSandbox.executeCryptoRpcForTest(
            JsonObject().apply {
                addProperty("method", "hmacSha256")
                addProperty("data", "payload")
                addProperty("key", "secret-key")
                addProperty("outputEncoding", "hex")
            }
        ).asString
        assertEquals(64, hmacRes.length)

        // AES-GCM decrypt
        val aesKey = ByteArray(16) { (it + 1).toByte() }
        val gcmIv = ByteArray(12) { (it + 10).toByte() }
        val aad = "meta-header".toByteArray(StandardCharsets.UTF_8)
        val plainText = "https://cdn.example/secret-stream.m3u8"
        val gcmCipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(aesKey, "AES"), GCMParameterSpec(128, gcmIv))
            updateAAD(aad)
        }
        val gcmCt = gcmCipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8))
        val gcmDecrypted = VegaProviderSandbox.executeCryptoRpcForTest(
            JsonObject().apply {
                addProperty("method", "aesGcmDecrypt")
                addProperty("ciphertext", Base64.getEncoder().encodeToString(gcmCt))
                addProperty("key", Base64.getEncoder().encodeToString(aesKey))
                addProperty("iv", Base64.getEncoder().encodeToString(gcmIv))
                addProperty("aad", "meta-header")
            }
        ).asString
        assertEquals(plainText, gcmDecrypted)

        // AES-CBC decrypt
        val cbcIv = ByteArray(16) { (it + 3).toByte() }
        val cbcCipher = Cipher.getInstance("AES/CBC/PKCS5Padding").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(aesKey, "AES"), IvParameterSpec(cbcIv))
        }
        val cbcCt = cbcCipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8))
        val cbcDecrypted = VegaProviderSandbox.executeCryptoRpcForTest(
            JsonObject().apply {
                addProperty("method", "aesCbcDecrypt")
                addProperty("ciphertext", Base64.getEncoder().encodeToString(cbcCt))
                addProperty("key", Base64.getEncoder().encodeToString(aesKey))
                addProperty("keyEncoding", "base64")
                addProperty("iv", Base64.getEncoder().encodeToString(cbcIv))
                addProperty("ivEncoding", "base64")
            }
        ).asString
        assertEquals(plainText, cbcDecrypted)

        // ECDH P-256 + HKDF-SHA256
        val clientPair = VegaProviderSandbox.executeCryptoRpcForTest(
            JsonObject().apply {
                addProperty("method", "ecdhP256")
                addProperty("action", "generateKeyPair")
            }
        ).asJsonObject
        val clientPrivB64 = clientPair.get("privateKeyBase64").asString
        val clientPubB64Url = clientPair.get("publicKeyBase64Url").asString

        val serverKp = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }.generateKeyPair()
        val serverPub = serverKp.public as ECPublicKey
        val serverRawPub = ByteArray(65).apply {
            this[0] = 0x04
            val x = serverPub.w.affineX.toByteArray().let { if (it.size > 32) it.copyOfRange(it.size - 32, it.size) else it }
            val y = serverPub.w.affineY.toByteArray().let { if (it.size > 32) it.copyOfRange(it.size - 32, it.size) else it }
            System.arraycopy(x, 0, this, 1 + (32 - x.size), x.size)
            System.arraycopy(y, 0, this, 33 + (32 - y.size), y.size)
        }
        val serverPubB64Url = Base64.getUrlEncoder().withoutPadding().encodeToString(serverRawPub)

        // Derive client-side secret via sandbox
        val derivedClient = VegaProviderSandbox.executeCryptoRpcForTest(
            JsonObject().apply {
                addProperty("method", "ecdhP256")
                addProperty("action", "deriveSecret")
                addProperty("privateKeyBase64", clientPrivB64)
                addProperty("serverPublicKeyBase64Url", serverPubB64Url)
            }
        ).asJsonObject.get("sharedSecret").asString

        // Derive server-side secret directly
        val clientPubBytes = Base64.getUrlDecoder().decode(clientPubB64Url)
        val kf = java.security.KeyFactory.getInstance("EC")
        val clientEcPub = kf.generatePublic(
            java.security.spec.ECPublicKeySpec(
                java.security.spec.ECPoint(
                    BigInteger(1, clientPubBytes.copyOfRange(1, 33)),
                    BigInteger(1, clientPubBytes.copyOfRange(33, 65))
                ),
                serverPub.params
            )
        )
        val serverKa = KeyAgreement.getInstance("ECDH").apply {
            init(serverKp.private)
            doPhase(clientEcPub, true)
        }
        val expectedShared = serverKa.generateSecret().let { s ->
            ByteArray(32).apply {
                if (s.size >= 32) System.arraycopy(s, s.size - 32, this, 0, 32)
                else System.arraycopy(s, 0, this, 32 - s.size, s.size)
            }
        }
        assertEquals(Base64.getEncoder().encodeToString(expectedShared), derivedClient)

        val hkdfOut = VegaProviderSandbox.executeCryptoRpcForTest(
            JsonObject().apply {
                addProperty("method", "hkdfSha256")
                addProperty("ikm", derivedClient)
                addProperty("salt", Base64.getEncoder().encodeToString("salt".toByteArray()))
                addProperty("info", "zenith-test")
                addProperty("length", 32)
            }
        ).asString
        val expectedHkdf = Base64.getEncoder().encodeToString(
            MovieBoxPlayV2Crypto.hkdfSha256(expectedShared, "salt".toByteArray(), "zenith-test".toByteArray(), 32)
        )
        assertEquals(expectedHkdf, hkdfOut)
    }

    @Test
    fun resolverAndHealthInspectorUseRemoteJsOverrideAndHonorStripDefaultReferer() = runBlocking {
        val filesRoot = tempFolder.newFolder("files_override")
        val jsCode = "// remote moviebox_web extractor placeholder"
        val sha = sha256Hex(jsCode)
        val manifestUrl = "https://raw.githubusercontent.com/oamsh/Zenith-Movies/master/providers-manifest.json"
        val jsUrl = "https://raw.githubusercontent.com/oamsh/Zenith-Movies/master/remote_providers/moviebox_web/extract.js"
        val manifestJson = """
            {
              "schemaVersion": 1,
              "providers": [
                {
                  "id": "moviebox_web",
                  "version": 1,
                  "mode": "extract",
                  "modules": [
                    { "name": "extract", "url": "$jsUrl", "sha256": "$sha" }
                  ]
                }
              ]
            }
        """.trimIndent()

        val mgr = RemoteProviderSyncManager(
            filesRoot = filesRoot,
            prefs = InMemoryPrefs(),
            httpClient = mockHttpClient { url ->
                when (url) {
                    manifestUrl -> 200 to manifestJson
                    jsUrl -> 200 to jsCode
                    else -> 404 to ""
                }
            },
            manifestUrlProvider = { manifestUrl },
            installedVersionCode = 11
        )
        RemoteProviderSyncManager.setInstanceForTest(mgr)
        mgr.syncProviders(force = true)
        assertTrue(RemoteJsProviderRunner.hasExtractOverride("moviebox_web"))

        RemoteJsProviderRunner.invokeOverrideForTest = { providerId, args ->
            assertEquals("moviebox_web", providerId)
            assertEquals(27205, args["tmdbId"])
            JsonArray().apply {
                add(JsonObject().apply {
                    addProperty("url", "https://cdn.hakunaymatata.com/stream/1080.mp4")
                    addProperty("serverName", "RemoteJS 1080p")
                    addProperty("qualityBadge", "1080p")
                    addProperty("cookie", "session=abc123")
                    addProperty("stripDefaultReferer", true)
                    add("headers", JsonObject().apply {
                        addProperty("User-Agent", UserAgent.MODERN_MOBILE_CHROME)
                    })
                    add("subtitles", JsonArray().apply {
                        add(JsonObject().apply {
                            addProperty("url", "https://cdn.hakunaymatata.com/sub/en.vtt")
                            addProperty("language", "en")
                            addProperty("label", "English (Remote)")
                        })
                    })
                })
            }
        }

        MultiProviderResolver.streamingSourceModeOverrideForTest = StreamingSourceMode.MULTI_CLOUD
        MultiProviderResolver.enabledProviderOrderOverrideForTest = listOf("moviebox_web")
        MultiProviderResolver.excludedQualitiesOverrideForTest = emptySet()
        MultiProviderResolver.metadataResolverOverrideForTest = { id, title, isTv, s, e ->
            MultiProviderResolver.ResolvedMediaMeta(
                tmdbId = id,
                title = title,
                year = "2010",
                releaseDate = "2010-07-16",
                imdbId = "tt1375666",
                isTv = isTv,
                season = s,
                episode = e
            )
        }

        val resolved = MultiProviderResolver.resolveAllStreams(
            tmdbId = 27205,
            initialTitle = "Inception",
            isTv = false,
            season = 1,
            episode = 1,
            onFirstStream = {},
            onStreamsUpdated = {}
        )
        assertEquals(1, resolved.size)
        val stream = resolved.first()
        assertEquals("moviebox_web", stream.providerId)
        assertEquals("RemoteJS 1080p", stream.serverName)
        assertEquals("session=abc123", stream.cookie)
        assertTrue(stream.stripDefaultReferer)
        assertEquals(StreamMediaType.PROGRESSIVE, stream.mediaType)
        assertEquals(1, stream.subtitles.size)
        assertEquals("English (Remote)", stream.subtitles.first().label)

        // stripDefaultReferer=true must prevent injecting officialmoviebox.com Referer/Origin
        val strippedReq = StreamFastArbiter.buildProbeRequest(stream, "bytes=0-1")
        assertNull(strippedReq.header("Referer"))
        assertNull(strippedReq.header("Origin"))
        assertEquals("session=abc123", strippedReq.header("Cookie"))

        // Whereas stripDefaultReferer=false for moviebox_web keeps the MovieBox Referer/Origin
        val defaultReq = StreamFastArbiter.buildProbeRequest(stream.copy(stripDefaultReferer = false), "bytes=0-1")
        assertNotNull(defaultReq.header("Referer"))
        assertNotNull(defaultReq.header("Origin"))

        // ProviderHealthInspector.inspectSingleProvider should also route moviebox_web through RemoteJsProviderRunner
        RemoteJsProviderRunner.invokeOverrideForTest = { providerId, _ ->
            assertEquals("moviebox_web", providerId)
            JsonArray().apply {
                add(JsonObject().apply {
                    addProperty("url", "http://127.0.0.1:1/video.mp4")
                    addProperty("serverName", "RemoteInspector 1080p")
                    addProperty("qualityBadge", "1080p")
                })
            }
        }
        val healthReport = ProviderHealthInspector.inspectSingleProvider("moviebox_web")
        assertEquals("moviebox_web", healthReport.providerId)
        assertEquals(1, healthReport.streamCount)
        assertEquals(ProviderHealthStatus.DEGRADED, healthReport.status)

        // Unexpected JS exception must return null so callers safely fall back to Kotlin
        RemoteJsProviderRunner.invokeOverrideForTest = { _, _ ->
            throw IllegalStateException("Simulated JS syntax crash")
        }
        assertNull(
            RemoteJsProviderRunner.extractStreamsOrNull(
                providerId = "moviebox_web",
                tmdbId = 27205,
                imdbId = "tt1375666",
                title = "Inception",
                year = "2010",
                isTv = false,
                season = 1,
                episode = 1,
                onStreamFound = {}
            )
        )
    }

    private class InMemoryPrefs : android.content.SharedPreferences {
        private val map = java.util.concurrent.ConcurrentHashMap<String, Any?>()
        override fun getAll(): MutableMap<String, *> = HashMap(map)
        override fun getString(key: String?, defValue: String?): String? = (map[key] as? String) ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (map[key] as? Set<String>)?.toMutableSet() ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = (map[key] as? Int) ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = (map[key] as? Long) ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = (map[key] as? Float) ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = (map[key] as? Boolean) ?: defValue
        override fun contains(key: String?): Boolean = key != null && map.containsKey(key)
        override fun edit(): android.content.SharedPreferences.Editor = object : android.content.SharedPreferences.Editor {
            private val pending = HashMap<String, Any?>()
            private var clearAll = false
            override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { if (key != null) pending[key] = values?.toSet() }
            override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
            override fun remove(key: String?) = apply { if (key != null) pending[key] = null }
            override fun clear() = apply { clearAll = true }
            override fun commit(): Boolean {
                if (clearAll) map.clear()
                pending.forEach { (k, v) -> if (v == null) map.remove(k) else map[k] = v }
                return true
            }
            override fun apply() { commit() }
        }
        override fun registerOnSharedPreferenceChangeListener(listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener?) {}
    }
}
