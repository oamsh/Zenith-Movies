package com.oam.zenithmovies.data.provider

import androidx.media3.common.MimeTypes
import com.oam.zenithmovies.data.repository.StreamPreferencePolicy
import com.oam.zenithmovies.streaming.engine.StreamFastArbiter
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.util.Base64

class VidPrimeProviderTest {

    @Before
    fun setUp() {
        VidPrimeProvider.resetForTest()
    }

    @After
    fun tearDown() {
        VidPrimeProvider.resetForTest()
    }

    @Test
    fun urlBuildersAndProxyUnwrappingAreExact() {
        assertEquals(
            "https://vidprime.top/api/vidora/v1/movie/27205?source=vjej",
            VidPrimeProvider.buildApiUrl("https://vidprime.top/", 27205, isTv = false, season = 1, episode = 1, sourceKey = "vjej")
        )
        assertEquals(
            "https://vidprime.top/api/vidora/v1/tv/1396/2/4?source=x9pv",
            VidPrimeProvider.buildApiUrl("https://vidprime.top/", 1396, isTv = true, season = 2, episode = 4, sourceKey = "x9pv")
        )
        assertEquals(
            "https://vidprime.top/tv/1396/1/1",
            VidPrimeProvider.buildPageUrl("https://vidprime.top/", 1396, isTv = true, season = 1, episode = 1)
        )

        val encodedData = Base64.getEncoder().encodeToString(
            "Origin=https://play.xpass.top|Referer=https://play.xpass.top/".toByteArray(StandardCharsets.UTF_8)
        )
        val proxyUrl =
            "https://cd.lostareyou.lol/proxy?url=https%3A%2F%2Fvip.1x2.space%2Fplaylist%2Fabc%2Fmaster.m3u8&data=$encodedData&type=/index.m3u8"
        val unwrapped = VidPrimeProvider.unwrapProxyTarget(proxyUrl, "https://vidprime.top")
        assertEquals("https://vip.1x2.space/playlist/abc/master.m3u8", unwrapped.url)
        assertEquals("https://play.xpass.top", unwrapped.headers["Origin"])
        assertEquals("https://play.xpass.top/", unwrapped.headers["Referer"])
    }

    @Test
    fun mediaInterceptorRewritesDisguisedHtmlAndImageMpegTsSegments() {
        val mpegTsBytes = byteArrayOf(0x47, 0x40, 0x11, 0x10, 0x00, 0x42, 0xF0.toByte(), 0x25)
        val terminalInterceptor = Interceptor { chain ->
            val req = chain.request()
            val ct = when {
                req.url.encodedPath.endsWith(".html") -> "text/html; charset=utf-8"
                req.url.encodedPath.endsWith(".jpg") -> "image/jpeg"
                else -> "text/html"
            }
            val body = if (req.url.encodedPath.contains("bad")) "<html>blocked</html>".toByteArray() else mpegTsBytes
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .header("Content-Type", ct)
                .body(body.toResponseBody(ct.toMediaType()))
                .build()
        }

        val client = OkHttpClient.Builder()
            .addInterceptor(VidPrimeProvider.createMediaInterceptor())
            .addInterceptor(terminalInterceptor)
            .build()

        client.newCall(Request.Builder().url("https://cdn.example/seg1.html").build()).execute().use { resp ->
            assertEquals("video/mp2t", resp.header("Content-Type"))
            assertEquals(mpegTsBytes.size, resp.body?.bytes()?.size)
        }
        client.newCall(Request.Builder().url("https://cdn.example/seg2.jpg").build()).execute().use { resp ->
            assertEquals("video/mp2t", resp.header("Content-Type"))
        }
        client.newCall(Request.Builder().url("https://cdn.example/bad.html").build()).execute().use { resp ->
            assertTrue(resp.header("Content-Type").orEmpty().startsWith("text/html"))
        }
    }

    @Test
    fun parsePlayerKeyAndRestOpenSubtitlesHandleBundleAndSrtLinks() {
        val sampleJs = """
            var ux=`aabbccddeeff00112233445566778899aabbccddeeff00112233445566778899`;
            var Pb=[{key:`vjej`,label:`Echo`,lang:`English`},{key:`x9pv`,label:`Nimbus`,lang:`Original`}];
        """.trimIndent()
        val (key, servers) = VidPrimeProvider.parsePlayerKeyAndServersFromJs(sampleJs)
        assertEquals("aabbccddeeff00112233445566778899aabbccddeeff00112233445566778899", key)
        assertEquals(2, servers.size)
        assertEquals("Nimbus", servers[1].label)

        val restJson = """
            [
              {
                "LanguageName": "Hindi",
                "MovieReleaseName": "Inception.2010.1080p",
                "SubDownloadLink": "https://dl.opensubtitles.org/en/download/src-api/vrf-1/file/12345.gz"
              },
              {
                "LanguageName": "English",
                "MovieReleaseName": "Inception.2010.BluRay",
                "SubDownloadLink": "https://dl.opensubtitles.org/en/download/src-api/vrf-2/file/67890.gz"
              }
            ]
        """.trimIndent()
        val subs = VidPrimeProvider.parseRestOpenSubtitlesJson(restJson)
        assertEquals(2, subs.size)
        assertEquals("en", subs[0].language)
        assertEquals("hi", subs[1].language)
        assertTrue(subs[0].url.contains("download/subencoding-utf8/"))
        assertFalse(subs[0].url.endsWith(".gz"))
        assertEquals(MimeTypes.APPLICATION_SUBRIP, subs[0].mimeType)
    }

    @Test
    fun extractStreams_refreshesKeyOn401UnwrapsProxyHandlesDiscreteQualitiesAndMergesAllSubs() = runBlocking {
        val mpegTsBytes = byteArrayOf(0x47, 0x40, 0x11, 0x10, 0x00, 0x42, 0xF0.toByte(), 0x25)
        val refreshedKey = "111122223333444455556666777788889999aaaabbbbccccddddeeeeffff0000"
        val encodedHeaderData = Base64.getEncoder().encodeToString(
            "Origin=https://play.xpass.top|Referer=https://play.xpass.top/".toByteArray(StandardCharsets.UTF_8)
        )
        val nimbusMaster = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="English",LANGUAGE="eng",DEFAULT=YES
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="Hindi",LANGUAGE="hin",DEFAULT=NO
            #EXT-X-STREAM-INF:BANDWIDTH=4406071,RESOLUTION=1920x800
            1080p/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2384282,RESOLUTION=1280x534
            720p/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=732007,RESOLUTION=640x266
            360p/index.m3u8
        """.trimIndent()
        val childM3u = """
            #EXTM3U
            #EXTINF:10.0,
            seg_0001.html
        """.trimIndent()

        val mockClient = OkHttpClient.Builder()
            .addInterceptor(VidPrimeProvider.createMediaInterceptor())
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                fun resp(code: Int, ct: String, bodyBytes: ByteArray) = Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("OK")
                    .header("Content-Type", ct)
                    .body(bodyBytes.toResponseBody(ct.toMediaType()))
                    .build()

                when {
                    url == "https://vidprime.mock/movie/27205" ->
                        resp(200, "text/html", "<script type=\"module\" src=\"/assets/main-new123.js\"></script>".toByteArray())
                    url == "https://vidprime.mock/assets/main-new123.js" ->
                        resp(
                            200,
                            "application/javascript",
                            "var ux=`$refreshedKey`,Pb=[{key:`vjej`,label:`Echo`,lang:`English`},{key:`x9pv`,label:`Nimbus`,lang:`Original`}];".toByteArray()
                        )
                    url.startsWith("https://vidprime.mock/api/vidora/v1/movie/27205?source=vjej") -> {
                        if (req.header("x-player-key") != refreshedKey) {
                            resp(401, "application/json", """{"result":false,"message":"Unauthorized"}""".toByteArray())
                        } else {
                            resp(
                                200,
                                "application/json",
                                """
                                {
                                  "result": true,
                                  "imdb_id": "tt1375666",
                                  "sources": [
                                    {
                                      "url": "https://cdn.echo.mock/720/index.m3u8",
                                      "qualities": [
                                        {"height": 1080, "url": "https://cdn.echo.mock/1080/index.m3u8"},
                                        {"height": 720, "url": "https://cdn.echo.mock/720/index.m3u8"}
                                      ],
                                      "tracks": [
                                        {"file": "https://subs.mock/track_en.vtt", "label": "English (Direct)"}
                                      ]
                                    }
                                  ]
                                }
                                """.trimIndent().toByteArray()
                            )
                        }
                    }
                    url.startsWith("https://vidprime.mock/api/vidora/v1/movie/27205?source=x9pv") ->
                        resp(
                            200,
                            "application/json",
                            """
                            {
                              "result": true,
                              "imdb_id": "tt1375666",
                              "sources": [
                                {
                                  "url": "https://cd.lostareyou.lol/proxy?url=https%3A%2F%2Fvip.nimbus.mock%2Fpl%2Fmaster.m3u8&data=$encodedHeaderData&type=/index.m3u8",
                                  "tracks": [],
                                  "qualities": []
                                }
                              ]
                            }
                            """.trimIndent().toByteArray()
                        )
                    url == "https://cdn.echo.mock/1080/index.m3u8" || url == "https://cdn.echo.mock/720/index.m3u8" ->
                        resp(200, "application/vnd.apple.mpegurl", childM3u.toByteArray())
                    url == "https://cdn.echo.mock/1080/seg_0001.html" || url == "https://cdn.echo.mock/720/seg_0001.html" ->
                        resp(206, "image/jpeg", mpegTsBytes)
                    url == "https://vip.nimbus.mock/pl/master.m3u8" -> {
                        if (req.header("Origin") != "https://play.xpass.top") {
                            resp(403, "text/html", "Forbidden".toByteArray())
                        } else {
                            resp(200, "application/vnd.apple.mpegurl", nimbusMaster.toByteArray())
                        }
                    }
                    url == "https://vip.nimbus.mock/pl/1080p/index.m3u8" ->
                        resp(200, "application/vnd.apple.mpegurl", childM3u.toByteArray())
                    url == "https://vip.nimbus.mock/pl/1080p/seg_0001.html" ->
                        resp(200, "text/html; charset=utf-8", mpegTsBytes)
                    url == "https://stremio.mock/subtitles/movie/tt1375666.json" ->
                        resp(
                            200,
                            "application/json",
                            """{"subtitles":[{"url":"https://subs.stremio.mock/en.srt","lang":"eng"}]}""".toByteArray()
                        )
                    url == "https://opensub.mock/search/imdbid-1375666" ->
                        resp(
                            200,
                            "application/json",
                            """[{"LanguageName":"Hindi","SubDownloadLink":"https://dl.opensubtitles.org/en/download/file/999.gz"}]""".toByteArray()
                        )
                    else -> resp(404, "text/plain", "not found".toByteArray())
                }
            })
            .build()

        VidPrimeProvider.httpClientOverrideForTest = mockClient
        VidPrimeProvider.baseUrlOverrideForTest = "https://vidprime.mock"
        VidPrimeProvider.stremioSubBaseOverrideForTest = "https://stremio.mock"
        VidPrimeProvider.openSubRestBaseOverrideForTest = "https://opensub.mock"

        val streams = VidPrimeProvider.extractStreams(
            tmdbId = 27205,
            title = "Inception",
            isTv = false,
            season = 1,
            episode = 1
        )

        // Expected: 2 discrete Echo streams (1080p, 720p) + 1 unwrapped Nimbus adaptive master HLS
        assertEquals(3, streams.size)
        val echo1080 = streams.firstOrNull { it.url == "https://cdn.echo.mock/1080/index.m3u8" }
        val echo720 = streams.firstOrNull { it.url == "https://cdn.echo.mock/720/index.m3u8" }
        val nimbus = streams.firstOrNull { it.url == "https://vip.nimbus.mock/pl/master.m3u8" }
        assertNotNull(echo1080)
        assertNotNull(echo720)
        assertNotNull(nimbus)
        assertEquals("1080p", echo1080!!.qualityBadge)
        assertEquals("720p", echo720!!.qualityBadge)
        assertTrue(nimbus!!.serverName.contains("1080p/720p/360p"))
        assertTrue(nimbus.isMultiAudio)
        assertEquals("https://play.xpass.top", nimbus.headers["Origin"])

        val subLangs = echo1080.subtitles.map { it.language }.toSet()
        assertTrue(subLangs.contains("en"))
        assertTrue(subLangs.contains("hi"))
        assertTrue(echo1080.subtitles.any { it.url == "https://subs.mock/track_en.vtt" })
        assertTrue(echo1080.subtitles.any { it.url.contains("subencoding-utf8") })
    }

    @Test
    fun registrationPreferencePolicyAndHealthInspectorWireVidPrime() = runBlocking {
        assertTrue(StreamPreferencePolicy.DEFAULT_PROVIDER_ORDER.contains(VidPrimeProvider.PROVIDER_ID))
        assertEquals("VidPrime", RemoteJsProviderRunner.displayNameForProvider("vidprime"))

        VidPrimeProvider.extractionOverrideForTest = { _, _, _, _, _ ->
            listOf(
                StreamItem(
                    url = "https://cdn.vidprime.mock/master.m3u8",
                    mediaType = StreamMediaType.HLS,
                    title = "Inception",
                    providerId = VidPrimeProvider.PROVIDER_ID,
                    providerName = VidPrimeProvider.PROVIDER_NAME,
                    serverName = "VidPrime Nimbus · 1080p/720p",
                    qualityBadge = "1080p"
                )
            )
        }
        val report = ProviderHealthInspector.evaluateExtractedStreams(
            providerId = "vidprime",
            streams = VidPrimeProvider.extractStreams(27205, "Inception", false, 1, 1),
            timedOut = false,
            errorMessage = null,
            cdnProbe = { stream ->
                StreamFastArbiter.ProbeResult(stream = stream, isHealthy = true, latencyMs = 31L)
            }
        )
        assertEquals(ProviderHealthStatus.HEALTHY, report.status)
        assertEquals("vidprime", report.providerId)
        assertEquals(1, report.streamCount)
    }
}
