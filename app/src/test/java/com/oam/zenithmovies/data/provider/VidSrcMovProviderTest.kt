package com.oam.zenithmovies.data.provider

import com.google.gson.JsonParser
import com.oam.zenithmovies.data.repository.StreamPreferencePolicy
import com.oam.zenithmovies.streaming.engine.StreamFastArbiter
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class VidSrcMovProviderTest {

    @Before
    fun setUp() {
        VidSrcMovProvider.resetForTest()
    }

    @After
    fun tearDown() {
        VidSrcMovProvider.resetForTest()
    }

    @Test
    fun urlBuildersAndPhotoStripOffsetCalculationAreExact() {
        assertEquals(
            "https://vidsrc.mov/embed/movie/27205",
            VidSrcMovProvider.buildSiteEmbedUrl("https://vidsrc.mov/", 27205, isTv = false, season = 1, episode = 1)
        )
        assertEquals(
            "https://vidsrc.mov/embed/tv/1396/1/1",
            VidSrcMovProvider.buildSiteEmbedUrl("https://vidsrc.mov/", 1396, isTv = true, season = 1, episode = 1)
        )
        assertEquals(
            "https://vidsrc.sh/vs_src.php?type=movie&id=27205",
            VidSrcMovProvider.buildVsSrcApiUrl("https://vidsrc.sh/", 27205, isTv = false, season = 1, episode = 1)
        )
        assertEquals(
            "https://vidsrc.sh/vs_src.php?type=tv&id=1396&season=2&episode=4",
            VidSrcMovProvider.buildVsSrcApiUrl("https://vidsrc.sh/", 1396, isTv = true, season = 2, episode = 4)
        )

        // Exact offset captured from live Inception /staticp/ segment: 0xf352377 - 0xf3303dd = 139162
        assertEquals(
            139162L,
            VidSrcMovProvider.parsePhotoOffsetBytes(
                "/staticp/f3303dd4dcf3b8d878522113352917a6/6a909f4727881a3469bd52fa9b42122c/o1FqqAKev2QNg5Y3tp-PQw-f352377.jpg"
            )
        )
        assertEquals(0L, VidSrcMovProvider.parsePhotoOffsetBytes("/assets/rings.svg"))

        val tvCfg = JsonParser.parseString(
            """
            {
              "streamBase": "https://data.vidsrc.sh/api.php?type=tv&tmdb=1396",
              "apiToken": "tok123"
            }
            """.trimIndent()
        ).asJsonObject
        assertEquals(
            "https://pool.example.space/api.php?type=tv&tmdb=1396&season=1&episode=1&stream_urls&api_token=tok123",
            VidSrcMovProvider.buildStreamApiUrl(tvCfg, "pool.example.space", isTv = true, season = 1, episode = 1)
        )
    }

    @Test
    fun mediaInterceptor_stampsTokenShiftsRangeAndStripsPhotoPrefixBytes() {
        val origin = "https://stream.vidsrc.mock"
        VidSrcMovProvider.registerHostToken(
            streamOrigin = origin,
            token = "tok-live-99",
            genToken = "gen-abc",
            playerOrigin = "https://player.vidsrc.mock"
        )

        // Construct /staticp/ URL with photoCut = 0x10 (16 bytes): ckPrefix = 0x1000000, hex2 = 0x1000010
        val segUrl = "$origin/staticp/10000000000000000000000000000000/6a909f4727881a3469bd52fa9b42122c/AbCdEfGhIjKlMnOpQrStUv-1000010.jpg"
        assertEquals(16L, VidSrcMovProvider.parsePhotoOffsetBytes(segUrl))

        val fakeJpegPrefix = ByteArray(16) { 0xFF.toByte() }
        val realTsPayload = ByteArray(188) { idx ->
            if (idx == 0) 0x47.toByte() else (idx and 0xFF).toByte()
        }
        val wrappedSegment = fakeJpegPrefix + realTsPayload

        val client = OkHttpClient.Builder()
            .addInterceptor(VidSrcMovProvider.createMediaInterceptor())
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                assertEquals("tok-live-99", req.url.queryParameter("token"))
                val range = req.header("Range")
                if (range != null) {
                    assertEquals("bytes=16-143", range)
                    val slice = wrappedSegment.copyOfRange(16, 144)
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(206)
                        .message("Partial Content")
                        .header("Content-Type", "image/jpeg")
                        .header("Content-Range", "bytes 16-143/204")
                        .body(slice.toResponseBody("image/jpeg".toMediaType()))
                        .build()
                } else {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "image/jpeg")
                        .header("Content-Length", wrappedSegment.size.toString())
                        .body(wrappedSegment.toResponseBody("image/jpeg".toMediaType()))
                        .build()
                }
            })
            .build()

        // 1. Full GET strips leading 16 bytes on the fly and repairs Content-Type & Content-Length
        val fullResp = client.newCall(okhttp3.Request.Builder().url(segUrl).build()).execute()
        assertEquals(200, fullResp.code)
        assertEquals("video/mp2t", fullResp.header("Content-Type"))
        assertEquals("188", fullResp.header("Content-Length"))
        assertArrayEquals(realTsPayload, fullResp.body!!.bytes())

        // 2. Range GET shifts Range downstream by +16 and shifts Content-Range back by -16
        val rangeResp = client.newCall(
            okhttp3.Request.Builder().url(segUrl).header("Range", "bytes=0-127").build()
        ).execute()
        assertEquals(206, rangeResp.code)
        assertEquals("video/mp2t", rangeResp.header("Content-Type"))
        assertEquals("bytes 0-127/188", rangeResp.header("Content-Range"))
        assertArrayEquals(realTsPayload.copyOfRange(0, 128), rangeResp.body!!.bytes())
    }

    @Test
    fun extractStreams_movieRotatesWrapperDecryptsWasmStripsStaticpAndLoadsMultiAudioAndSubs() = runBlocking {
        val mockJpegPrefix = ByteArray(16) { 0xD8.toByte() }
        val mockTs = ByteArray(188) { i -> if (i == 0) 0x47.toByte() else (i and 0xFF).toByte() }
        val mockStaticpBody = mockJpegPrefix + mockTs

        val plpId = "ugZaIU-bMkIROk0K0k-zWtHb6La0SMBmDknrrJvraCV_Y05DUupCJiSHaDRwY_B3NKcTmApKxAn7xuE4v9cjZJC9jdHdPg"
        val mockClient = OkHttpClient.Builder()
            .addInterceptor(VidSrcMovProvider.createMediaInterceptor())
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val u = req.url.toString()
                when {
                    u == "https://oldwrapper.mock/vs_src.php?type=movie&id=27205" -> {
                        textResponse(req, 502, "text/html", "Bad Gateway")
                    }
                    u == "https://vidsrc.mock/embed/movie/27205" -> {
                        textResponse(
                            req,
                            200,
                            "text/html",
                            """<html><body><iframe src="https://vidsrc.sh.mock/embed/movie/27205/" allowfullscreen></iframe></body></html>"""
                        )
                    }
                    u == "https://vidsrc.sh.mock/vs_src.php?type=movie&id=27205" -> {
                        textResponse(
                            req,
                            200,
                            "application/json",
                            """{"src":"https://player.mock/embed/movie/27205?vs=abc"}"""
                        )
                    }
                    u == "https://player.mock/embed/movie/27205?vs=abc" -> {
                        textResponse(
                            req,
                            200,
                            "text/html",
                            """
                            <script>window.CFG = {"metaApi":"https://data.mock/api.php?type=movie&tmdb=27205","playerUrl":"/embed/player/movie/27205?vs=p1"};</script>
                            """.trimIndent()
                        )
                    }
                    u == "https://data.mock/api.php?type=movie&tmdb=27205" -> {
                        textResponse(
                            req,
                            200,
                            "application/json",
                            """
                            {
                              "status_code": "200",
                              "data": {
                                "title": "Inception 2010",
                                "imdb_id": "tt1375666",
                                "file_name": "Inception.2010.Dual.Audio.Hindi.English.1080p.WEB-DL.mkv",
                                "stream_urls_api_host": "pool.mock"
                              },
                              "default_subs": [
                                {"url": "https://subs.mock/default-en.vtt", "lang": "eng", "label": "English (Default)"}
                              ]
                            }
                            """.trimIndent()
                        )
                    }
                    u == "https://player.mock/embed/player/movie/27205?vs=p1" -> {
                        textResponse(
                            req,
                            200,
                            "text/html",
                            """
                            <script>window.CONFIG = {"mediaType":"movie","api":"https://data.mock/api.php?type=movie&tmdb=27205&stream_urls","apiToken":"tok-api-1"};</script>
                            """.trimIndent()
                        )
                    }
                    u == "https://subs.stremio.mock/subtitles/movie/tt1375666.json" -> {
                        textResponse(
                            req,
                            200,
                            "application/json",
                            """
                            {
                              "subtitles": [
                                {"url": "https://subs.stremio.mock/en1.srt", "lang": "eng", "MovieReleaseName": "Inception.1080p.WEB"},
                                {"url": "https://subs.stremio.mock/hi1.srt", "lang": "hin", "MovieReleaseName": "Inception.Hindi"}
                              ]
                            }
                            """.trimIndent()
                        )
                    }
                    u == "https://pool.mock/api.php?type=movie&tmdb=27205&stream_urls&api_token=tok-api-1" -> {
                        textResponse(
                            req,
                            200,
                            "application/json",
                            """
                            {
                              "status_code": "200",
                              "gen_token": "gen-xyz",
                              "vs": {"w": 5994492, "wasm_url": "https://data.mock/wasm.php?w=5994492"},
                              "data": {
                                "stream_urls": "ZW5jcnlwdGVkLXBheWxvYWQ=",
                                "file_name": "Inception.2010.Dual.Audio.Hindi.English.1080p.mkv"
                              }
                            }
                            """.trimIndent()
                        )
                    }
                    u == "https://data.mock/wasm.php?w=5994492" -> {
                        bytesResponse(req, 200, "application/wasm", byteArrayOf(0x00, 0x61, 0x73, 0x6d, 0x01, 0x00, 0x00, 0x00))
                    }
                    u == "https://cdn.vidsrc.mock/generate.php?api_token=gen-xyz" -> {
                        textResponse(req, 200, "text/plain", "edge-tok-777")
                    }
                    u == "https://cdn.vidsrc.mock/plp/$plpId?token=edge-tok-777" -> {
                        textResponse(
                            req,
                            200,
                            "application/vnd.apple.mpegurl",
                            """
                            #EXTM3U
                            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="Hindi",LANGUAGE="hi",DEFAULT=YES
                            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="English",LANGUAGE="en",DEFAULT=NO
                            #EXT-X-STREAM-INF:BANDWIDTH=4406071,RESOLUTION=1920x800,AUDIO="aud"
                            /plp/$plpId/0f9b738af906eb91d8f5b3fab14e78cc
                            #EXT-X-STREAM-INF:BANDWIDTH=2384282,RESOLUTION=1280x534,AUDIO="aud"
                            /plp/$plpId/ceb64c203f772a72ce6f369846db72cf
                            #EXT-X-STREAM-INF:BANDWIDTH=732007,RESOLUTION=640x266,AUDIO="aud"
                            /plp/$plpId/6a909f4727881a3469bd52fa9b42122c
                            """.trimIndent()
                        )
                    }
                    u.startsWith("https://cdn.vidsrc.mock/plp/$plpId/0f9b738af906eb91d8f5b3fab14e78cc") -> {
                        assertEquals("edge-tok-777", req.url.queryParameter("token"))
                        textResponse(
                            req,
                            200,
                            "application/vnd.apple.mpegurl",
                            """
                            #EXTM3U
                            #EXTINF:5.005,
                            /staticp/10000000000000000000000000000000/6a909f4727881a3469bd52fa9b42122c/AbCdEfGhIjKlMnOpQrStUv-1000010.jpg
                            """.trimIndent()
                        )
                    }
                    u.startsWith("https://cdn.vidsrc.mock/staticp/") -> {
                        assertEquals("edge-tok-777", req.url.queryParameter("token"))
                        bytesResponse(req, 200, "image/jpeg", mockStaticpBody)
                    }
                    else -> textResponse(req, 404, "text/plain", "Not Found: $u")
                }
            })
            .build()

        VidSrcMovProvider.httpClientOverrideForTest = mockClient
        VidSrcMovProvider.baseUrlOverrideForTest = "https://vidsrc.mock"
        VidSrcMovProvider.wrapperUrlOverrideForTest = "https://oldwrapper.mock"
        VidSrcMovProvider.stremioSubBaseOverrideForTest = "https://subs.stremio.mock"
        VidSrcMovProvider.wasmDecryptOverrideForTest = { wKey, wasmBytes, enc ->
            assertEquals("5994492", wKey)
            assertEquals("ZW5jcnlwdGVkLXBheWxvYWQ=", enc)
            assertTrue(wasmBytes.size >= 8)
            listOf("https://cdn.vidsrc.mock/plp/$plpId")
        }

        val emitted = ArrayList<StreamItem>()
        val streams = VidSrcMovProvider.extractStreams(
            tmdbId = 27205,
            title = "Inception",
            isTv = false,
            season = 1,
            episode = 1,
            imdbId = "tt1375666",
            originalLanguage = "en",
            onStreamFound = { emitted += it }
        )

        assertEquals(1, streams.size)
        assertEquals(1, emitted.size)
        val item = streams.first()
        assertEquals(VidSrcMovProvider.PROVIDER_ID, item.providerId)
        assertEquals(StreamMediaType.HLS, item.mediaType)
        assertEquals("1080p", item.qualityBadge)
        assertTrue(item.serverName.contains("1080p/720p/360p"))
        assertTrue(item.isMultiAudio)
        assertTrue(item.audioLanguages.containsAll(listOf("hi", "en")))
        assertTrue(item.subtitles.any { it.url == "https://subs.mock/default-en.vtt" })
        assertTrue(item.subtitles.any { it.url == "https://subs.stremio.mock/en1.srt" })
        assertTrue(item.subtitles.any { it.url == "https://subs.stremio.mock/hi1.srt" })
    }

    @Test
    fun registeredInPolicyAndHealthInspector() = runBlocking {
        assertTrue(StreamPreferencePolicy.DEFAULT_PROVIDER_ORDER.contains(VidSrcMovProvider.PROVIDER_ID))
        assertEquals("VidSrc.mov", RemoteJsProviderRunner.displayNameForProvider("vidsrc_mov"))

        VidSrcMovProvider.extractionOverrideForTest = { _, _, _, _, _ ->
            listOf(
                StreamItem(
                    url = "https://cdn.vidsrc.mock/plp/sample?token=t1",
                    mediaType = StreamMediaType.HLS,
                    providerId = VidSrcMovProvider.PROVIDER_ID,
                    providerName = VidSrcMovProvider.PROVIDER_NAME,
                    serverName = "VidSrc.mov Server 1 · 1080p/720p",
                    qualityBadge = "1080p"
                )
            )
        }

        val report = ProviderHealthInspector.evaluateExtractedStreams(
            providerId = "vidsrc_mov",
            streams = VidSrcMovProvider.extractStreams(27205, "Inception", false, 1, 1),
            timedOut = false,
            errorMessage = null,
            cdnProbe = { stream ->
                StreamFastArbiter.ProbeResult(stream = stream, isHealthy = true, latencyMs = 31L)
            }
        )
        assertEquals(ProviderHealthStatus.HEALTHY, report.status)
        assertEquals("vidsrc_mov", report.providerId)
        assertEquals(1, report.streamCount)
    }

    @Test
    fun stampTokenOverwriteAndPoolFallbackWithoutChildProbeWorkCleanly() = runBlocking {
        val raw = "https://cdn.vidsrc.mock/plp/abc1234567890123456789012345678901234567890?token=old_tok"
        assertEquals(raw, VidSrcMovProvider.stampTokenOnUrl(raw, "new_tok"))
        assertEquals(
            "https://cdn.vidsrc.mock/plp/abc1234567890123456789012345678901234567890?token=new_tok",
            VidSrcMovProvider.stampTokenOnUrl(raw, "new_tok", overwrite = true)
        )

        VidSrcMovProvider.registerHostToken(
            streamOrigin = "https://cdn.vidsrc.mock",
            token = "tok-live",
            genToken = "gen",
            playerOrigin = "https://player.mock"
        )
        assertTrue(VidSrcMovProvider.isKnownVidSrcHost("cdn.vidsrc.mock"))
    }

    private fun textResponse(
        request: okhttp3.Request,
        code: Int,
        contentType: String,
        body: String
    ): Response = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message(if (code in 200..299) "OK" else "Error")
        .body(body.toResponseBody(contentType.toMediaType()))
        .build()

    private fun bytesResponse(
        request: okhttp3.Request,
        code: Int,
        contentType: String,
        bytes: ByteArray
    ): Response = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message(if (code in 200..299) "OK" else "Error")
        .body(bytes.toResponseBody(contentType.toMediaType()))
        .build()
}
