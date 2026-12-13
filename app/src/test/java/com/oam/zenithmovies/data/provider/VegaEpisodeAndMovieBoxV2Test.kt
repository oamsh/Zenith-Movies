package com.oam.zenithmovies.data.provider

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger
import java.net.InetSocketAddress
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

class VegaEpisodeAndMovieBoxV2Test {

    @Test
    fun extractEpisodeSectionIgnoresHeadCssCommentForEpisode1AndEpisode2() {
        val mdriveHtml = """
            <!DOCTYPE html>
            <html>
            <head>
              <style>
                /* Episode labels — EP01, EP02, Ep 01, etc. */
                .ep-title { color: #fff; }
              </style>
            </head>
            <body>
              <main>
                <div class="entry-content">
                  <p>Episodes: 1-12 Complete Hindi WEB-DL</p>
                  <h5><span style="color:#ff0000;">Ep01</span></h5>
                  <p><a href="https://hubcloud.mov/drive/ep1token">HubCloud [DD]</a></p>
                  <h5><span style="color:#ff0000;">Ep02</span></h5>
                  <p><a href="https://hubcloud.mov/drive/ep2token">HubCloud [DD]</a></p>
                  <h5><span style="color:#ff0000;">Ep03</span></h5>
                  <p><a href="https://hubcloud.mov/drive/ep3token">HubCloud [DD]</a></p>
                </div>
              </main>
            </body>
            </html>
        """.trimIndent()

        val ep1 = VegaMoviesProvider.extractEpisodeSection(mdriveHtml, 1)
        assertTrue("Episode 1 slice must keep ep1token, got: $ep1", ep1.contains("ep1token"))
        assertFalse("Episode 1 slice must not spill into ep2token", ep1.contains("ep2token"))

        val ep2 = VegaMoviesProvider.extractEpisodeSection(mdriveHtml, 2)
        assertTrue("Episode 2 slice must keep ep2token, got: $ep2", ep2.contains("ep2token"))
        assertFalse("Episode 2 slice must not include ep1token from <head>", ep2.contains("ep1token"))
        assertFalse("Episode 2 slice must not spill into ep3token", ep2.contains("ep3token"))

        val ep3 = VegaMoviesProvider.extractEpisodeSection(mdriveHtml, 3)
        assertTrue("Episode 3 slice must keep ep3token, got: $ep3", ep3.contains("ep3token"))
        assertFalse("Episode 3 slice must not include ep2token", ep3.contains("ep2token"))
    }

    @Test
    fun extractEpisodeSectionHandlesNexdriveDashMarkersAndSkipsTagAttributes() {
        val nexdriveHtml = """
            <html>
            <head><title>Campus Diaries EP01-EP12</title></head>
            <body>
              <div class="entry-content">
                <p>Episodes: 1-12 [Hindi]</p>
                <p data-label="Episode 02 spoiler">-:Episodes: 1:-</p>
                <p><a href="https://fastdl.beer/embed?download=s1e1">G-Direct</a> <a href="https://vcloud.my/ep01vcloud">V-Cloud</a></p>
                <p>-:Episodes: 2:-</p>
                <p><a href="https://fastdl.beer/embed?download=s1e2">G-Direct</a> <a href="https://vcloud.my/ep02vcloud">V-Cloud</a></p>
              </div>
            </body>
            </html>
        """.trimIndent()

        val ep1 = VegaMoviesProvider.extractEpisodeSection(nexdriveHtml, 1)
        assertTrue(ep1.contains("fastdl.beer/embed?download=s1e1"))
        assertTrue(ep1.contains("ep01vcloud"))
        assertFalse(ep1.contains("ep02vcloud"))
    }

    @Test
    fun fetchFromMoviesDriveFiltersTargetSeasonAcrossMultiSeasonPostsAndSeparateHits() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val baseUrl = "http://127.0.0.1:${server.address.port}"

        server.createContext("/search.php") { ex ->
            val q = ex.requestURI.query.orEmpty()
            val payload = if (q.contains("Campus")) {
                """
                {"hits":[
                  {"document":{"post_title":"Campus Diaries (Season 1 - 2) Hindi 1080p","permalink":"/campus-s1-s2/"}}
                ]}
                """.trimIndent()
            } else {
                """
                {"hits":[
                  {"document":{"post_title":"College Romance Season 2 Hindi 1080p","permalink":"/cr-s2/"}},
                  {"document":{"post_title":"College Romance Season 1 Hindi 1080p","permalink":"/cr-s1/"}}
                ]}
                """.trimIndent()
            }
            val bytes = payload.toByteArray()
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }

        server.createContext("/campus-s1-s2/") { ex ->
            val html = """
                <html><body>
                  <a href="$baseUrl/archive/s2-1080a">Season 2 1080p HQ [400MB]</a>
                  <a href="$baseUrl/archive/s2-1080b">Season 2 1080p WEB-DL [350MB]</a>
                  <a href="$baseUrl/archive/s2-720a">Season 2 720p [200MB]</a>
                  <a href="$baseUrl/archive/s2-720b">Season 2 720p x265 [180MB]</a>
                  <a href="$baseUrl/archive/s2-480a">Season 2 480p [120MB]</a>
                  <a href="$baseUrl/archive/s2-1080c">Season 2 1080p HEVC [300MB]</a>
                  <a href="$baseUrl/archive/s1-1080a">Season 1 1080p [350MB]</a>
                  <a href="$baseUrl/archive/s1-720a">Season 1 720p [200MB]</a>
                </body></html>
            """.trimIndent().toByteArray()
            ex.sendResponseHeaders(200, html.size.toLong())
            ex.responseBody.use { it.write(html) }
        }

        server.createContext("/cr-s1/") { ex ->
            val html = """<html><body><a href="$baseUrl/archive/cr-s1-1080">Season 1 1080p</a></body></html>""".toByteArray()
            ex.sendResponseHeaders(200, html.size.toLong())
            ex.responseBody.use { it.write(html) }
        }

        server.createContext("/cr-s2/") { ex ->
            val html = """<html><body><a href="$baseUrl/archive/cr-s2-1080">Season 2 1080p</a></body></html>""".toByteArray()
            ex.sendResponseHeaders(200, html.size.toLong())
            ex.responseBody.use { it.write(html) }
        }

        server.start()
        try {
            val plainHttp = OkHttpClient()
            val localFetcher: (String) -> String? = { u ->
                plainHttp.newCall(Request.Builder().url(u).build()).execute().use { r ->
                    if (r.isSuccessful) r.body?.string() else null
                }
            }
            val s1Candidates = VegaMoviesProvider.fetchFromMoviesDrive(
                title = "Campus Diaries",
                year = "2022",
                isTv = true,
                season = 1,
                driveMirrorsOverride = listOf(baseUrl),
                htmlFetcherOverride = localFetcher
            )
            assertEquals(2, s1Candidates.size)
            assertTrue(s1Candidates.all { it.downloadUrl.contains("/s1-") })

            val separateHitS1 = VegaMoviesProvider.fetchFromMoviesDrive(
                title = "College Romance",
                year = "2018",
                isTv = true,
                season = 1,
                driveMirrorsOverride = listOf(baseUrl),
                htmlFetcherOverride = localFetcher
            )
            assertEquals(1, separateHitS1.size)
            assertEquals("$baseUrl/archive/cr-s1-1080", separateHitS1.first().downloadUrl)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun movieBoxPlayV2CryptoRoundTripsEcdhHkdfHmacAndAesGcm() {
        val clientKp = MovieBoxPlayV2Crypto.generateClientKeyPair()
        assertEquals(65, clientKp.publicKeyUncompressed.size)
        assertEquals(0x04.toByte(), clientKp.publicKeyUncompressed[0])

        // Simulated server P-256 keypair
        val serverKpg = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"), SecureRandom())
        }
        val serverKp = serverKpg.generateKeyPair()
        val serverPub = serverKp.public as ECPublicKey
        fun fix32(v: BigInteger): ByteArray {
            val raw = v.toByteArray()
            return ByteArray(32).also { out ->
                if (raw.size >= 32) System.arraycopy(raw, raw.size - 32, out, 0, 32)
                else System.arraycopy(raw, 0, out, 32 - raw.size, raw.size)
            }
        }
        val serverPubUncompressed = ByteArray(65).apply {
            this[0] = 0x04
            System.arraycopy(fix32(serverPub.w.affineX), 0, this, 1, 32)
            System.arraycopy(fix32(serverPub.w.affineY), 0, this, 33, 32)
        }

        val salt = "server-salt-16b!".toByteArray(StandardCharsets.UTF_8)
        val kid = "kid_test_1"
        val site = "h5-official"
        val cryptoJson = JsonObject().apply {
            addProperty("status", "ok")
            addProperty("kid", kid)
            addProperty("site", site)
            addProperty("server_public_key", MovieBoxPlayV2Crypto.b64UrlEncode(serverPubUncompressed))
            addProperty("salt", MovieBoxPlayV2Crypto.b64UrlEncode(salt))
            addProperty("server_time", 1_780_000_000L)
            addProperty("expires_at", 1_780_003_600L)
        }

        val clientSession = MovieBoxPlayV2Crypto.deriveSession(clientKp, cryptoJson, nowMs = 1_780_000_000_000L)

        // Server computes shared secret with client public key
        val clientPubBytes = clientKp.publicKeyUncompressed
        val cx = BigInteger(1, clientPubBytes.copyOfRange(1, 33))
        val cy = BigInteger(1, clientPubBytes.copyOfRange(33, 65))
        val reconstructedClientPub = KeyFactory.getInstance("EC")
            .generatePublic(ECPublicKeySpec(ECPoint(cx, cy), serverPub.params))
        val serverKa = KeyAgreement.getInstance("ECDH").apply {
            init(serverKp.private)
            doPhase(reconstructedClientPub, true)
        }
        val serverShared = serverKa.generateSecret().let { raw ->
            if (raw.size == 32) raw else ByteArray(32).also { out ->
                System.arraycopy(raw, (raw.size - 32).coerceAtLeast(0), out, (32 - raw.size).coerceAtLeast(0), minOf(raw.size, 32))
            }
        }

        val aesInfo = JsonArray().apply { add("wefeed-play"); add(1); add(kid); add(site) }
            .toString().toByteArray(StandardCharsets.UTF_8)
        val signInfo = JsonArray().apply { add("wefeed-play-sign"); add(1); add(kid); add(site) }
            .toString().toByteArray(StandardCharsets.UTF_8)
        val serverAesKey = MovieBoxPlayV2Crypto.hkdfSha256(serverShared, salt, aesInfo, 32)
        val serverSignKey = MovieBoxPlayV2Crypto.hkdfSha256(serverShared, salt, signInfo, 32)

        val params = mapOf(
            "subjectId" to "7731014282535944144",
            "detailPath" to "campus-diaries-hindi-gouP7RT76d9",
            "se" to "1",
            "ep" to "1",
            "streamSignType" to "1"
        )
        val reqId = "reqIdFixed123456"
        val watchPageUrl = "https://officialmoviebox.com/movies/campus-diaries-hindi-gouP7RT76d9?id=7731014282535944144"
        val headers = MovieBoxPlayV2Crypto.buildSignHeaders(
            clientSession,
            params,
            requestId = reqId,
            timestamp = "1780000005",
            pageUrl = watchPageUrl
        )

        val fpHeader = headers["X-Play-Fingerprint"].orEmpty()
        assertTrue("Expected non-blank X-Play-Fingerprint header", fpHeader.isNotBlank())
        val fpJson = JsonParser.parseString(
            String(MovieBoxPlayV2Crypto.b64UrlDecode(fpHeader), StandardCharsets.UTF_8)
        ).asJsonObject
        assertEquals(1, fpJson.get("v").asInt)
        assertEquals("ssr-movieboxId", fpJson.get("pId").asString)
        assertEquals(watchPageUrl, fpJson.get("url").asString)
        assertTrue(fpJson.has("d") && fpJson.get("d").isJsonObject)
        assertEquals("u", fpJson.getAsJsonObject("e").get("c").asString)
        assertEquals("u", fpJson.getAsJsonObject("e").get("g").asString)

        val signInput = MovieBoxPlayV2Crypto.buildSignInput(
            params,
            keyId = kid,
            requestId = reqId,
            version = "1",
            timestamp = "1780000005"
        )
        val expectedSig = MovieBoxPlayV2Crypto.b64UrlEncode(
            Mac.getInstance("HmacSHA256").run {
                init(SecretKeySpec(serverSignKey, "HmacSHA256"))
                doFinal(signInput)
            }
        )
        assertEquals(expectedSig, headers["X-Play-Signature"])

        // Server encrypts response payload
        val iv = "12byte_iv_01".toByteArray(StandardCharsets.UTF_8)
        val aad = JsonArray().apply { add(1); add(kid); add(site); add(reqId) }
            .toString().toByteArray(StandardCharsets.UTF_8)
        val expectedPlain = """{"hasResource":true,"streams":[{"resolutions":"1080","url":"https://cdn.example/video.mp4"}]}"""
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(serverAesKey, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(aad)
        val ciphertext = cipher.doFinal(expectedPlain.toByteArray(StandardCharsets.UTF_8))

        val decrypted = MovieBoxPlayV2Crypto.decryptPayload(
            session = clientSession,
            requestId = reqId,
            ivBase64Url = MovieBoxPlayV2Crypto.b64UrlEncode(iv),
            ciphertextBase64Url = MovieBoxPlayV2Crypto.b64UrlEncode(ciphertext)
        )
        assertEquals(expectedPlain, decrypted)
        val parsed = JsonParser.parseString(decrypted).asJsonObject
        assertTrue(parsed.get("hasResource").asBoolean)
        assertEquals(1, parsed.getAsJsonArray("streams").size())
    }
}
