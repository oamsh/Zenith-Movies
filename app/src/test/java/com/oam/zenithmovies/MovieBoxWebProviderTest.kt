package com.oam.zenithmovies

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.oam.zenithmovies.data.provider.MovieBoxWebProvider
import com.oam.zenithmovies.data.provider.MultiProviderResolver
import com.oam.zenithmovies.data.provider.StreamCacheManager
import com.oam.zenithmovies.data.provider.VidFastProvider
import com.oam.zenithmovies.data.provider.VidLinkProvider
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.util.Base64
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class MovieBoxWebProviderTest {

    @Before
    fun setUp() {
        MovieBoxWebProvider.resetForTest()
        VidLinkProvider.extractionOverrideForTest = null
        VidFastProvider.extractionOverrideForTest = null
        StreamCacheManager.clear()
        MultiProviderResolver.clearAllEmbedProbeStateForTest()
    }

    @After
    fun tearDown() {
        MovieBoxWebProvider.resetForTest()
        VidLinkProvider.extractionOverrideForTest = null
        VidFastProvider.extractionOverrideForTest = null
        StreamCacheManager.clear()
        MultiProviderResolver.clearAllEmbedProbeStateForTest()
    }

    /**
     * Builds a deterministic mock MovieBox Web HTTP client implementing:
     * - `/newWeb/searchResult?keyword=...` returning Nuxt 3 `__NUXT_DATA__` HTML
     * - `/wefeed-h5api-bff/play/crypto/session` with real P-256 ECDH + HKDF-SHA256
     * - `/wefeed-h5api-bff/subject/play/v2` verifying X-Play-Signature & encrypting sources with AES-256-GCM
     * - `/wefeed-h5api-bff/subject/caption` returning WebVTT subtitles
     */
    private fun createDeterministicMovieBoxClient(): OkHttpClient {
        val kpg = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"), SecureRandom())
        }
        val serverKp: KeyPair = kpg.generateKeyPair()
        val serverPub = serverKp.public as ECPublicKey
        fun toFixed32(v: BigInteger): ByteArray {
            val raw = v.toByteArray()
            return ByteArray(32).also { out ->
                if (raw.size >= 32) System.arraycopy(raw, raw.size - 32, out, 0, 32)
                else System.arraycopy(raw, 0, out, 32 - raw.size, raw.size)
            }
        }
        val serverPubUncompressed = ByteArray(65).apply {
            this[0] = 0x04
            System.arraycopy(toFixed32(serverPub.w.affineX), 0, this, 1, 32)
            System.arraycopy(toFixed32(serverPub.w.affineY), 0, this, 33, 32)
        }
        val b64Enc = Base64.getUrlEncoder().withoutPadding()
        val b64Dec = Base64.getUrlDecoder()
        val salt = "test-salt-16byte".toByteArray(StandardCharsets.UTF_8)
        val kid = "kid_test_mb"
        val site = "officialmoviebox.com"

        val activeAesKey = AtomicReference<ByteArray?>(null)
        val activeSignKey = AtomicReference<ByteArray?>(null)

        fun hkdf(ikm: ByteArray, s: ByteArray, info: ByteArray): ByteArray {
            val macPrk = Mac.getInstance("HmacSHA256").apply {
                init(SecretKeySpec(s, "HmacSHA256"))
            }
            val prk = macPrk.doFinal(ikm)
            val macExpand = Mac.getInstance("HmacSHA256").apply {
                init(SecretKeySpec(prk, "HmacSHA256"))
            }
            macExpand.update(info)
            macExpand.update(1.toByte())
            return macExpand.doFinal()
        }

        val nuxtSearchHtml = """
            <!DOCTYPE html>
            <html>
            <body>
              <script type="application/json" id="__NUXT_DATA__">[
                {"subjectId": 1, "detailPath": 2, "title": 3, "season": 4, "subjectType": 5},
                "3729187177100706864",
                "mirzapur-hindi-E0KUPvrItr4",
                "Mirzapur [Hindi] S1",
                1,
                2
              ]</script>
            </body>
            </html>
        """.trimIndent()

        val playPayloadJson = """
            {
              "hasResource": true,
              "limited": false,
              "streams": [
                {
                  "id": "stream_1080",
                  "format": "MP4",
                  "resolutions": "1080",
                  "url": "https://cdn.example.invalid/mirzapur/s1e1_1080p.mp4",
                  "vipLocked": false
                },
                {
                  "id": "stream_720",
                  "format": "HLS",
                  "resolutions": "720",
                  "url": "https://cdn.example.invalid/mirzapur/s1e1_720p.m3u8",
                  "vipLocked": false,
                  "signHeaderKey": "X-MB-Token",
                  "signCookie": "mb-tok-123"
                }
              ]
            }
        """.trimIndent()

        return OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                when {
                    path == "/newWeb/searchResult" -> {
                        val kw = req.url.queryParameter("keyword").orEmpty()
                        assertTrue("Expected query keyword for Mirzapur, got '$kw'", kw.contains("Mirzapur", true))
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(nuxtSearchHtml.toResponseBody("text/html; charset=utf-8".toMediaType()))
                            .build()
                    }

                    path == "/wefeed-h5api-bff/play/crypto/session" -> {
                        assertEquals("token=", req.header("Cookie"))
                        assertEquals("en", req.header("X-Request-Lang"))
                        assertEquals("https://officialmoviebox.com", req.header("Origin"))
                        val buf = Buffer()
                        req.body?.writeTo(buf)
                        val bodyJson = JsonParser.parseString(buf.readUtf8()).asJsonObject
                        val clientPubBytes = b64Dec.decode(bodyJson.get("client_public_key").asString)
                        val cx = BigInteger(1, clientPubBytes.copyOfRange(1, 33))
                        val cy = BigInteger(1, clientPubBytes.copyOfRange(33, 65))
                        val clientPub = KeyFactory.getInstance("EC")
                            .generatePublic(ECPublicKeySpec(ECPoint(cx, cy), serverPub.params))
                        val ka = KeyAgreement.getInstance("ECDH").apply {
                            init(serverKp.private)
                            doPhase(clientPub, true)
                        }
                        val rawShared = ka.generateSecret()
                        val shared = if (rawShared.size == 32) rawShared else ByteArray(32).also { out ->
                            val copy = minOf(rawShared.size, 32)
                            System.arraycopy(rawShared, rawShared.size - copy, out, 32 - copy, copy)
                        }
                        val aesInfo = JsonArray().apply { add("wefeed-play"); add(1); add(kid); add(site) }
                            .toString().toByteArray(StandardCharsets.UTF_8)
                        val signInfo = JsonArray().apply { add("wefeed-play-sign"); add(1); add(kid); add(site) }
                            .toString().toByteArray(StandardCharsets.UTF_8)
                        activeAesKey.set(hkdf(shared, salt, aesInfo))
                        activeSignKey.set(hkdf(shared, salt, signInfo))

                        val sessionResp = JsonObject().apply {
                            addProperty("code", 0)
                            add("crypto", JsonObject().apply {
                                addProperty("status", "ok")
                                addProperty("v", 1)
                                addProperty("kid", kid)
                                addProperty("site", site)
                                addProperty("server_public_key", b64Enc.encodeToString(serverPubUncompressed))
                                addProperty("salt", b64Enc.encodeToString(salt))
                                addProperty("server_time", 1_796_728_000L)
                                addProperty("expires_at", 1_796_731_600L)
                            })
                        }
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(sessionResp.toString().toResponseBody("application/json".toMediaType()))
                            .build()
                    }

                    path == "/wefeed-h5api-bff/subject/play/v2" -> {
                        val fpHeader = req.header("X-Play-Fingerprint").orEmpty()
                        if (fpHeader.isBlank()) {
                            return@addInterceptor Response.Builder()
                                .request(req)
                                .protocol(Protocol.HTTP_1_1)
                                .code(406)
                                .message("Not Acceptable")
                                .body("""{"code":406,"message":"missing fingerprint"}""".toResponseBody("application/json".toMediaType()))
                                .build()
                        }
                        val fpJson = JsonParser.parseString(
                            String(b64Dec.decode(fpHeader), StandardCharsets.UTF_8)
                        ).asJsonObject
                        assertEquals(1, fpJson.get("v").asInt)
                        assertEquals("ssr-movieboxId", fpJson.get("pId").asString)
                        assertEquals(req.header("Referer"), fpJson.get("url").asString)
                        assertTrue(req.header("Referer").orEmpty().contains("type=%2Fmovie%2Fdetail"))
                        assertEquals("en", req.header("X-Request-Lang"))
                        assertEquals("https://officialmoviebox.com", req.header("Origin"))
                        assertEquals("token=", req.header("Cookie"))

                        val reqId = req.header("X-Play-Request-Id").orEmpty()
                        val sig = req.header("X-Play-Signature").orEmpty()
                        val ts = req.header("X-Play-Timestamp").orEmpty()
                        val ver = req.header("X-Play-Sign-Version").orEmpty()
                        val headerKid = req.header("X-Play-Key-Id").orEmpty()

                        // Verify request signature independently
                        val queryPairs = req.url.queryParameterNames.sorted().map { name ->
                            name to req.url.queryParameter(name).orEmpty()
                        }
                        fun writeU32(out: ByteArrayOutputStream, v: Int) {
                            out.write(ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(v).array())
                        }
                        fun writeChunk(out: ByteArrayOutputStream, s: String) {
                            val b = s.toByteArray(StandardCharsets.UTF_8)
                            writeU32(out, b.size)
                            out.write(b)
                        }
                        val signBytes = ByteArrayOutputStream().apply {
                            write("wefeed-play-sign-v1".toByteArray(StandardCharsets.UTF_8))
                            writeU32(this, queryPairs.size)
                            for ((k, v) in queryPairs) {
                                writeChunk(this, k)
                                writeChunk(this, v)
                            }
                            writeChunk(this, headerKid)
                            writeChunk(this, reqId)
                            writeChunk(this, ver)
                            writeChunk(this, ts)
                        }.toByteArray()
                        val expectedSig = b64Enc.encodeToString(
                            Mac.getInstance("HmacSHA256").run {
                                init(SecretKeySpec(activeSignKey.get()!!, "HmacSHA256"))
                                doFinal(signBytes)
                            }
                        )
                        assertEquals("MovieBox Play V2 signature mismatch", expectedSig, sig)

                        val iv = "12byte_iv_mb".toByteArray(StandardCharsets.UTF_8)
                        val aad = JsonArray().apply { add(1); add(kid); add(site); add(reqId) }
                            .toString().toByteArray(StandardCharsets.UTF_8)
                        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                            init(Cipher.ENCRYPT_MODE, SecretKeySpec(activeAesKey.get()!!, "AES"), GCMParameterSpec(128, iv))
                            updateAAD(aad)
                        }
                        val encrypted = cipher.doFinal(playPayloadJson.toByteArray(StandardCharsets.UTF_8))
                        val playResp = JsonObject().apply {
                            addProperty("code", 0)
                            add("data", JsonObject().apply {
                                addProperty("iv", b64Enc.encodeToString(iv))
                                addProperty("ciphertext", b64Enc.encodeToString(encrypted))
                            })
                        }
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(playResp.toString().toResponseBody("application/json".toMediaType()))
                            .build()
                    }

                    path == "/wefeed-h5api-bff/subject/caption" -> {
                        val capResp = """
                            {
                              "code": 0,
                              "data": {
                                "captions": [
                                  {
                                    "lan": "en",
                                    "lanName": "English",
                                    "url": "https://cdn.example.invalid/subs/mirzapur_s1e1.vtt"
                                  }
                                ]
                              }
                            }
                        """.trimIndent()
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(capResp.toResponseBody("application/json".toMediaType()))
                            .build()
                    }

                    else -> error("Unexpected request URL in MovieBoxWebProviderTest: ${req.url}")
                }
            }
            .build()
    }

    @Test
    fun testMovieBoxWebExtractionMirzapur() = runBlocking {
        MovieBoxWebProvider.httpClientOverrideForTest = createDeterministicMovieBoxClient()
        MovieBoxWebProvider.baseUrlOverrideForTest = "https://officialmoviebox.com"

        val streams = MovieBoxWebProvider.extractStreams(
            imdbId = "tt6473300",
            title = "Mirzapur",
            year = "2018",
            isTv = true,
            season = 1,
            episode = 1
        )

        assertTrue("Expected at least 1 stream for Mirzapur on MovieBox Web", streams.isNotEmpty())
        assertEquals(2, streams.size)
        val first = streams.first()
        assertTrue("Stream URL should not be blank", first.url.isNotBlank())
        assertTrue("Server name should be populated", first.serverName.isNotBlank())
        assertEquals("Hindi 1080", first.serverName)
        assertEquals("1080p", first.qualityBadge)
        assertEquals("MovieBox Web", first.providerName)
        assertEquals(1, first.subtitles.size)
        assertEquals("English", first.subtitles.first().label)
        assertEquals("mb-tok-123", streams[1].headers["X-MB-Token"])
    }

    @Test
    fun testMultiProviderResolverFallbackMirzapur() = runBlocking {
        MovieBoxWebProvider.httpClientOverrideForTest = createDeterministicMovieBoxClient()
        MovieBoxWebProvider.baseUrlOverrideForTest = "https://officialmoviebox.com"

        var tier1Called = false
        var vidLinkCalled = false
        var vidFastCalled = false

        // Override TMDB lookup deterministically (84105 = Mirzapur; avoids live network/API key dependency)
        MultiProviderResolver.metadataResolverOverrideForTest = { tmdbId, _, isTv, season, episode ->
            MultiProviderResolver.ResolvedMediaMeta(
                tmdbId = tmdbId,
                imdbId = "tt6473300",
                title = "Mirzapur",
                year = "2018",
                releaseDate = "2018-11-16",
                isTv = isTv,
                season = season,
                episode = episode
            )
        }
        // Tier 1 + HDHub4u/MoviesMod yield 0 streams, forcing MultiProviderResolver fallback to MovieBox Web
        MultiProviderResolver.primaryExtractorOverrideForTest = { _, _, _, _, _, _, _ ->
            tier1Called = true
            emptyList()
        }
        MultiProviderResolver.hdHubExtractorOverrideForTest = { _, _, _, _, _, _, _ -> emptyList() }
        MultiProviderResolver.moviesModExtractorOverrideForTest = { _, _, _, _, _, _, _ -> emptyList() }
        VidLinkProvider.extractionOverrideForTest = { _, _, _, _, _ ->
            vidLinkCalled = true
            emptyList()
        }
        VidFastProvider.extractionOverrideForTest = { _, _, _, _, _ ->
            vidFastCalled = true
            emptyList()
        }

        val collected = mutableListOf<String>()
        val streams = MultiProviderResolver.resolveAllStreams(
            tmdbId = 84105,
            initialTitle = "Mirzapur",
            isTv = true,
            season = 1,
            episode = 1,
            onFirstStream = { stream ->
                collected.add(stream.serverName)
            },
            onStreamsUpdated = { }
        )

        assertTrue("Expected Tier-1 VMovies extractor to run first", tier1Called)
        assertTrue("Expected fallback to resolve streams for Mirzapur", streams.isNotEmpty())
        assertTrue("Expected at least one stream emitted", collected.isNotEmpty())
        assertEquals("Hindi 1080", streams.first().serverName)
        assertFalse("Tier-3 VidLink should not run when MovieBox Web resolved streams", vidLinkCalled)
        assertFalse("Tier-4 VidFast should not run when MovieBox Web resolved streams", vidFastCalled)
    }

    @Test
    fun testH5Forbidden403FallsBackToMobileBffAndFiltersPreviews() = runBlocking {
        // 1. Mock H5 client returning HTTP 403 Forbidden on play/v2 and play
        val h5ForbiddenClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                when {
                    url.contains("/newWeb/searchResult") -> {
                        val html = """
                            <html><body>
                            <script type="application/json" id="__NUXT_DATA__">[
                              {"subjectId": 1, "detailPath": 2, "title": 3, "season": 4, "subjectType": 5},
                              "3729187177100706864", "mirzapur-hindi-E0KUPvrItr4", "Mirzapur [Hindi] S1", 1, 2
                            ]</script>
                            </body></html>
                        """.trimIndent()
                        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                            .code(200).message("OK")
                            .body(html.toResponseBody("text/html".toMediaType()))
                            .build()
                    }
                    url.contains("/play/crypto/session") -> {
                        val emptySession = """{"code":403,"reason":"Forbidden"}"""
                        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                            .code(403).message("Forbidden")
                            .body(emptySession.toResponseBody("application/json".toMediaType()))
                            .build()
                    }
                    url.contains("/wefeed-h5api-bff/subject/play") -> {
                        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                            .code(403).message("Forbidden")
                            .body("""{"code":403,"reason":"Forbidden","message":"invalid request"}""".toResponseBody("application/json".toMediaType()))
                            .build()
                    }
                    else -> Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                        .code(404).message("Not Found").body("".toResponseBody(null)).build()
                }
            }
            .build()

        // 2. Mock Mobile BFF returning visitor token, search results, full MP4 + DASH + trap/preview + captions
        val mobileMockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                val json = when {
                    url.contains("/wefeed-mobile-bff/user-api/visitor-login") ->
                        """{"code":0,"message":"ok","data":{"token":"guest-jwt-123"}}"""
                    url.contains("/wefeed-mobile-bff/subject-api/search/v2") ->
                        """{"code":0,"message":"ok","data":{"results":[{"topicType":"SUBJECT","subjects":[{"subjectId":"3729187177100706864","subjectType":2,"title":"Mirzapur [Hindi] S1","season":1,"durationSeconds":2500,"hasResource":true}]}]}}"""
                    url.contains("/wefeed-mobile-bff/subject-api/resource/v2") ->
                        """{"code":0,"message":"ok","data":{"list":[{"resourceId":"4907148445732979648","resourceLink":"https://bcdn6.hakunaymatata.com/resource/h265/mirzapur.mp4?sign=ok","resolution":720,"duration":2500,"extCaptions":[]}]}}"""
                    url.contains("/wefeed-mobile-bff/subject-api/play-info/v2") ->
                        """{"code":0,"message":"ok","data":{"streams":[{"format":"DASH","url":"https://sbcdn5.hakunaymatata.com/preview/trap/index.mpd","resolutions":"1080","duration":900,"signCookie":""},{"format":"DASH","url":"https://sbcdn5.hakunaymatata.com/dash/mirzapur/index_web.mpd","resolutions":"1080,720,480","duration":2500,"signCookie":"Edge-Cache-Cookie=abc"}]}}"""
                    url.contains("/wefeed-mobile-bff/subject-api/get-ext-captions") ->
                        """{"code":0,"message":"ok","data":{"extCaptions":[{"lan":"en","lanName":"English","url":"https://pacdn.aoneroom.com/sub/en.srt"}]}}"""
                    else -> """{"code":404}"""
                }
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK")
                    .body(json.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        MovieBoxWebProvider.httpClientOverrideForTest = h5ForbiddenClient
        MovieBoxWebProvider.baseUrlOverrideForTest = "https://officialmoviebox.com"
        com.oam.zenithmovies.data.provider.MovieBoxMobileBff.httpClientOverrideForTest = mobileMockClient
        com.oam.zenithmovies.data.provider.MovieBoxMobileBff.hostOverrideForTest = "https://apig.inmoviebox.com"

        val streams = MovieBoxWebProvider.extractStreams(
            imdbId = "tt6473300",
            title = "Mirzapur",
            year = "2018",
            isTv = true,
            season = 1,
            episode = 1
        )

        assertEquals(2, streams.size)
        // Highest quality (1080p DASH) comes first, preview URL was filtered out
        assertTrue(streams.none { it.url.contains("/preview/") })
        assertEquals("https://sbcdn5.hakunaymatata.com/dash/mirzapur/index_web.mpd", streams[0].url)
        assertEquals("1080p", streams[0].qualityBadge)
        assertEquals("Edge-Cache-Cookie=abc", streams[0].cookie)
        assertEquals("https://bcdn6.hakunaymatata.com/resource/h265/mirzapur.mp4?sign=ok", streams[1].url)
        assertEquals("720p", streams[1].qualityBadge)
        assertEquals(1, streams[0].subtitles.size)
        assertEquals("English", streams[0].subtitles.first().label)
    }

    @Test
    fun testMobileDirectCdnSkipsOfficialMovieBoxRefererInProbeRequest() {
        val mobileMp4 = com.oam.zenithmovies.streaming.model.StreamItem(
            url = "https://bcdn6.hakunaymatata.com/resource/h265/sample.mp4?sign=1",
            headers = mapOf("User-Agent" to "ExoPlayerLib/2.18.7"),
            providerId = "moviebox_web",
            providerName = "MovieBox Web",
            mediaType = com.oam.zenithmovies.streaming.model.StreamMediaType.PROGRESSIVE,
            isDirectFile = true
        )
        val probeReq = com.oam.zenithmovies.streaming.engine.StreamFastArbiter.buildProbeRequest(mobileMp4, "bytes=0-65535")
        assertTrue("bcdn6 mobile CDN must not receive officialmoviebox Referer", probeReq.header("Referer") == null)
        assertTrue("bcdn6 mobile CDN must not receive officialmoviebox Origin", probeReq.header("Origin") == null)

        val h5Stream = com.oam.zenithmovies.streaming.model.StreamItem(
            url = "https://sbcdn5.hakunaymatata.com/dash/sample/index.mpd",
            headers = mapOf(
                "User-Agent" to "Mozilla/5.0",
                "Referer" to "https://officialmoviebox.com/"
            ),
            providerId = "moviebox_web",
            providerName = "MovieBox Web",
            mediaType = com.oam.zenithmovies.streaming.model.StreamMediaType.DASH
        )
        val h5ProbeReq = com.oam.zenithmovies.streaming.engine.StreamFastArbiter.buildProbeRequest(h5Stream, null)
        assertEquals("https://officialmoviebox.com/", h5ProbeReq.header("Referer"))
    }

    @Test
    fun testLowPathUrlIsLabeled480pEvenWhenResolutionsSays1080() = runBlocking {
        assertEquals(
            "480p",
            MovieBoxWebProvider.resolveActualQualityBadge(
                "https://sbcdn5.hakunaymatata.com/low/480p/40164876/v1/1226980/index.mpd",
                "1080,720,480"
            )
        )
        assertEquals(
            "360p",
            MovieBoxWebProvider.resolveActualQualityBadge(
                "https://sbcdn5.hakunaymatata.com/low/360p/123/index.mpd",
                "1080,720,360"
            )
        )
        assertEquals(
            "1080p",
            MovieBoxWebProvider.resolveActualQualityBadge(
                "https://sbcdn5.hakunaymatata.com/dash/mirzapur/index_web.mpd",
                "1080,720,480"
            )
        )

        val h5EmptyClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(403).message("Forbidden")
                    .body("""{"code":403}""".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val mobileMockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                val json = when {
                    url.contains("/wefeed-mobile-bff/user-api/visitor-login") ->
                        """{"code":0,"message":"ok","data":{"token":"guest-jwt"}}"""
                    url.contains("/wefeed-mobile-bff/subject-api/search/v2") ->
                        """{"code":0,"message":"ok","data":{"results":[{"subjects":[{"subjectId":"2188973988783817112","title":"Panchayat [Hindi] S1-S5","subjectType":2,"season":5,"hasResource":true,"durationSeconds":2203}]}]}}"""
                    url.contains("/wefeed-mobile-bff/subject-api/resource/v2") ->
                        """{"code":0,"message":"ok","data":{"list":[{"resourceId":"1097","resourceLink":"https://bcdn6.hakunaymatata.com/resource/h265/panchayat.mp4?sign=ok","resolution":480,"duration":2203,"extCaptions":[]}]}}"""
                    url.contains("/wefeed-mobile-bff/subject-api/play-info/v2") ->
                        """{"code":0,"message":"ok","data":{"streams":[{"format":"DASH","url":"https://sbcdn5.hakunaymatata.com/low/480p/40164876/v1/1226980/index.mpd","resolutions":"1080,720,480","duration":2203,"signCookie":"Edge-Cache-Cookie=xyz"}]}}"""
                    else -> """{"code":404}"""
                }
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK")
                    .body(json.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        MovieBoxWebProvider.httpClientOverrideForTest = h5EmptyClient
        MovieBoxWebProvider.baseUrlOverrideForTest = "https://officialmoviebox.com"
        com.oam.zenithmovies.data.provider.MovieBoxMobileBff.httpClientOverrideForTest = mobileMockClient
        com.oam.zenithmovies.data.provider.MovieBoxMobileBff.hostOverrideForTest = "https://apig.inmoviebox.com"

        val streams = MovieBoxWebProvider.extractStreams(
            imdbId = "tt12004706",
            title = "Panchayat",
            year = "2020",
            isTv = true,
            season = 5,
            episode = 1
        )

        assertEquals(2, streams.size)
        assertTrue(streams.all { it.qualityBadge == "480p" })
        val dash = streams.first { it.url.contains("/low/480p/") }
        assertEquals("480p", dash.qualityBadge)
        assertEquals("Hindi 480p DASH", dash.serverName)
    }

    @Test
    fun testH5ApiSearchAndDownloadRecovers720pWhenPlayV2Returns406() = runBlocking {
        val h5Client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                when {
                    url.contains("/newWeb/searchResult") ->
                        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                            .code(200).message("OK")
                            .body("""<html><meta http-equiv="refresh" content="0; url=/web/searchResult?keyword=Avatar"></html>""".toResponseBody("text/html".toMediaType()))
                            .build()
                    url.contains("/wefeed-h5api-bff/subject/search") ->
                        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                            .code(200).message("OK")
                            .body("""{"code":0,"message":"ok","data":{"items":[{"subjectId":"1654274595068805784","detailPath":"avatar-hindi-CFH5SVTAcY1","title":"Avatar [Hindi]","subjectType":1,"hasResource":true}]}}""".toResponseBody("application/json".toMediaType()))
                            .build()
                    url.contains("/wefeed-h5api-bff/play/crypto/session") ->
                        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                            .code(403).message("Forbidden")
                            .body("""{"code":403}""".toResponseBody("application/json".toMediaType()))
                            .build()
                    url.contains("/wefeed-h5api-bff/subject/play") ->
                        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                            .code(403).message("Forbidden")
                            .body("""{"code":403}""".toResponseBody("application/json".toMediaType()))
                            .build()
                    url.contains("/wefeed-h5api-bff/subject/download") ->
                        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                            .code(200).message("OK")
                            .body("""{"code":0,"message":"ok","data":{"downloads":[{"format":"MP4","resolution":480,"vipLocked":false,"url":"https://bcdnw.hakunaymatata.com/resource/480.mp4?sign=1"},{"format":"MP4","resolution":720,"vipLocked":false,"url":"https://bcdnw.hakunaymatata.com/tran-audio/720.mp4?sign=2"},{"format":"MP4","resolution":1080,"vipLocked":true,"url":""}],"captions":[{"lan":"en","lanName":"English","url":"https://cacdn.hakunaymatata.com/sub/avatar.srt"}]}}""".toResponseBody("application/json".toMediaType()))
                            .build()
                    else ->
                        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                            .code(404).message("Not Found")
                            .body("{}".toResponseBody("application/json".toMediaType()))
                            .build()
                }
            }
            .build()

        MovieBoxWebProvider.httpClientOverrideForTest = h5Client
        MovieBoxWebProvider.baseUrlOverrideForTest = "https://officialmoviebox.com"

        val streams = MovieBoxWebProvider.extractStreams(
            imdbId = "tt0499549",
            title = "Avatar",
            year = "2009",
            isTv = false,
            season = 1,
            episode = 1
        )

        assertEquals(2, streams.size)
        assertEquals("720p", streams[0].qualityBadge)
        assertEquals("https://bcdnw.hakunaymatata.com/tran-audio/720.mp4?sign=2", streams[0].url)
        assertEquals("480p", streams[1].qualityBadge)
        assertEquals(1, streams[0].subtitles.size)
    }

    @Test
    fun testDoesNotShortCircuitOn480pHindiDubWhenOriginalHas1080p() = runBlocking {
        val h5Client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                when {
                    url.contains("/newWeb/searchResult") ->
                        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                            .code(200).message("OK")
                            .body("""<html></html>""".toResponseBody("text/html".toMediaType()))
                            .build()
                    url.contains("/wefeed-h5api-bff/subject/search") ->
                        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                            .code(200).message("OK")
                            .body(
                                """{"code":0,"message":"ok","data":{"items":[
                                  {"subjectId":"977486567826752424","detailPath":"inception-hindi","title":"Inception [Hindi]","subjectType":1,"hasResource":true},
                                  {"subjectId":"6391474290696802080","detailPath":"inception-orig","title":"Inception","subjectType":1,"hasResource":true}
                                ]}}""".trimIndent().toResponseBody("application/json".toMediaType())
                            )
                            .build()
                    url.contains("/wefeed-h5api-bff/subject/download") && url.contains("977486567826752424") ->
                        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                            .code(200).message("OK")
                            .body("""{"code":0,"message":"ok","data":{"downloads":[{"format":"MP4","resolution":480,"vipLocked":false,"url":"https://bcdnw.hakunaymatata.com/vegamovies/inc_hi_480.mp4"}],"captions":[]}}""".toResponseBody("application/json".toMediaType()))
                            .build()
                    url.contains("/wefeed-h5api-bff/subject/download") && url.contains("6391474290696802080") ->
                        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                            .code(200).message("OK")
                            .body("""{"code":0,"message":"ok","data":{"downloads":[{"format":"MP4","resolution":1080,"vipLocked":false,"url":"https://bcdnw.hakunaymatata.com/resource/inc_en_1080.mp4"}],"captions":[]}}""".toResponseBody("application/json".toMediaType()))
                            .build()
                    else ->
                        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                            .code(404).message("Not Found")
                            .body("{}".toResponseBody("application/json".toMediaType()))
                            .build()
                }
            }
            .build()

        MovieBoxWebProvider.httpClientOverrideForTest = h5Client
        MovieBoxWebProvider.baseUrlOverrideForTest = "https://officialmoviebox.com"

        val streams = MovieBoxWebProvider.extractStreams(
            imdbId = "tt1375666",
            title = "Inception",
            year = "2010",
            isTv = false,
            season = 1,
            episode = 1
        )

        assertEquals(2, streams.size)
        assertEquals("1080p", streams[0].qualityBadge)
        assertEquals("Original Audio 1080p", streams[0].serverName)
        assertEquals("480p", streams[1].qualityBadge)
        assertEquals("Hindi 480p", streams[1].serverName)
    }
}
