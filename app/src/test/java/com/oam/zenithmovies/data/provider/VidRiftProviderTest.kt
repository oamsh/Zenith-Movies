package com.oam.zenithmovies.data.provider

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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class VidRiftProviderTest {

    @Before
    fun setUp() {
        VidRiftProvider.resetForTest()
    }

    @After
    fun tearDown() {
        VidRiftProvider.resetForTest()
    }

    @Test
    fun extractBalancedJsonAfterMarker_handlesNestedObjectsAndStrings() {
        val html = """
            <script>
            var cfg={"a":{"b":[1,2,"}not-end"],"c":{"d":true}},"ok":"yes"};
            var next=1;
            </script>
        """.trimIndent()

        val extracted = VidRiftProvider.extractBalancedJsonAfterMarker(html, "var cfg=")
        assertEquals(
            """{"a":{"b":[1,2,"}not-end"],"c":{"d":true}},"ok":"yes"}""",
            extracted
        )
    }

    @Test
    fun parseSubtitlesFromText_ignoresPlaceholderCodesPrioritizesAndCapsPerLanguage() {
        val rawJson = """
            [
              {"file":"/api/subtitles/movie/27205/x2","lang":"x2","label":"Spanish"},
              {"file":"/api/subtitles/movie/27205/fr","label":"French"},
              {"file":"/api/subtitles/movie/27205/en","label":"English"},
              {"file":"/api/subtitles/movie/27205/en-2","label":"English 2"},
              {"file":"/api/subtitles/movie/27205/en-3","label":"English 3"},
              {"file":"/api/subtitles/movie/27205/en-4","label":"English 4"},
              {"file":"/api/subtitles/movie/27205/hi","label":"Hindi"},
              {"file":"/api/subtitles/movie/27205/ta","label":"Tamil"}
            ]
        """.trimIndent()

        val subs = VidRiftProvider.parseSubtitlesFromText(rawJson, "https://embed.vidrift.net")

        val placeholderFallback = subs.firstOrNull { it.url.endsWith("/x2") }
        assertNotNull(placeholderFallback)
        assertEquals("es", placeholderFallback?.language)

        assertEquals(3, subs.count { it.language == "en" })
        assertTrue(subs.any { it.url == "https://embed.vidrift.net/api/subtitles/movie/27205/hi" && it.language == "hi" })
        assertTrue(subs.any { it.url == "https://embed.vidrift.net/api/subtitles/movie/27205/ta" && it.language == "ta" })
        val firstEnIndex = subs.indexOfFirst { it.language == "en" }
        val frIndex = subs.indexOfFirst { it.language == "fr" }
        assertTrue(firstEnIndex in 0 until frIndex)
    }

    @Test
    fun buildMediaHeaders_omitsOriginUsesSameOriginScopesCookieAndStripsHakunaReferer() {
        val cdnHeaders = VidRiftProvider.buildMediaHeaders(
            streamUrl = "https://api.nexora728.top/proxy/master.m3u8",
            embedBase = "https://embed.vidrift.net",
            cookie = "cf_clearance=abc"
        )
        assertEquals("https://embed.vidrift.net/", cdnHeaders["Referer"])
        assertEquals("same-origin", cdnHeaders["Sec-Fetch-Site"])
        assertFalse(cdnHeaders.containsKey("Origin"))
        assertFalse("Do not leak embed cookie to third-party CDN", cdnHeaders.containsKey("Cookie"))

        val sameOriginHeaders = VidRiftProvider.buildMediaHeaders(
            streamUrl = "https://embed.vidrift.net/api/orion/movie/27205/master.m3u8",
            embedBase = "https://embed.vidrift.net",
            cookie = "cf_clearance=abc"
        )
        assertEquals("cf_clearance=abc", sameOriginHeaders["Cookie"])
        assertEquals("same-origin", sameOriginHeaders["Sec-Fetch-Site"])

        val hakunaHeaders = VidRiftProvider.buildMediaHeaders(
            streamUrl = "https://bcdnt.hakunaymatata.com/video/1080p.mp4",
            embedBase = "https://embed.vidrift.net",
            cookie = "cf_clearance=abc"
        )
        assertFalse(hakunaHeaders.containsKey("Referer"))
        assertFalse(hakunaHeaders.containsKey("Origin"))
    }

    @Test
    fun extractStreams_movieCollectsMultiQualityMultiAudioWrappedHlsMp4AndSubtitles() = runBlocking {
        VidRiftProvider.embedBaseUrlOverrideForTest = "https://embed.vidrift.net"
        VidRiftProvider.httpClientOverrideForTest = buildMockHttpClient { request ->
            val url = request.url.toString()
            when {
                url == "https://api.nexora728.top/polaris/master.m3u8" -> {
                    textResponse(
                        request,
                        200,
                        "application/vnd.apple.mpegurl",
                        """
                        #EXTM3U
                        #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="English",LANGUAGE="en",DEFAULT=YES,URI="https://api.nexora728.top/polaris/audio-en.m3u8"
                        #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="Hindi",LANGUAGE="hi",DEFAULT=NO,URI="https://api.nexora728.top/polaris/audio-hi.m3u8"
                        #EXT-X-STREAM-INF:BANDWIDTH=4800000,RESOLUTION=1920x1080,AUDIO="aud"
                        https://api.nexora728.top/polaris/1080p.m3u8
                        #EXT-X-STREAM-INF:BANDWIDTH=2400000,RESOLUTION=1280x720,AUDIO="aud"
                        https://api.nexora728.top/polaris/720p.m3u8
                        #EXT-X-STREAM-INF:BANDWIDTH=1100000,RESOLUTION=854x480,AUDIO="aud"
                        https://api.nexora728.top/polaris/480p.m3u8
                        """.trimIndent()
                    )
                }
                url == "https://api.nexora728.top/polaris/1080p.m3u8" -> {
                    textResponse(
                        request,
                        200,
                        "application/vnd.apple.mpegurl",
                        """
                        #EXTM3U
                        #EXT-X-TARGETDURATION:6
                        #EXTINF:6.0,
                        https://aquoria547.site/seg/001.png
                        """.trimIndent()
                    )
                }
                url == "https://aquoria547.site/seg/001.png" -> {
                    bytesResponse(
                        request,
                        206,
                        "image/png",
                        byteArrayOf(0x47, 0x40, 0x11, 0x10, 0x00, 0x00, 0xB0.toByte(), 0x0D)
                    )
                }
                url.startsWith("https://shedv455ess.com/lyra/") && url.endsWith(".m3u8") -> {
                    val segUrl = url.replace(".m3u8", "-seg0.ts")
                    textResponse(
                        request,
                        200,
                        "application/vnd.apple.mpegurl",
                        """
                        #EXTM3U
                        #EXT-X-TARGETDURATION:6
                        #EXTINF:6.0,
                        $segUrl
                        """.trimIndent()
                    )
                }
                url.startsWith("https://shedv455ess.com/lyra/") && url.endsWith("-seg0.ts") -> {
                    bytesResponse(request, 206, "video/mp2t", byteArrayOf(0x47, 0x40, 0x11, 0x10))
                }
                url == "https://embed.vidrift.net/api/orion/movie/27205/master.m3u8" -> {
                    textResponse(
                        request,
                        200,
                        "application/vnd.apple.mpegurl",
                        """
                        #EXTM3U
                        #EXT-X-STREAM-INF:BANDWIDTH=900000,RESOLUTION=854x480
                        https://embed.vidrift.net/api/orion/movie/27205/480p.m3u8
                        """.trimIndent()
                    )
                }
                url == "https://embed.vidrift.net/api/orion/movie/27205/480p.m3u8" -> {
                    textResponse(
                        request,
                        200,
                        "application/vnd.apple.mpegurl",
                        """
                        #EXTM3U
                        #EXT-X-TARGETDURATION:6
                        #EXTINF:6.0,
                        https://embed.vidrift.net/api/orion/movie/27205/seg0.ts
                        """.trimIndent()
                    )
                }
                url == "https://embed.vidrift.net/api/orion/movie/27205/seg0.ts" -> {
                    bytesResponse(request, 206, "video/mp2t", byteArrayOf(0x47, 0x40, 0x11, 0x10))
                }
                url == "https://bcdnt.hakunaymatata.com/video/rigel-1080.mp4" -> {
                    if (request.header("Referer") != null) {
                        textResponse(request, 429, "text/plain", "Too Many Requests")
                    } else {
                        bytesResponse(
                            request,
                            206,
                            "video/mp4",
                            byteArrayOf(0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70, 0x69, 0x73, 0x6F, 0x6D)
                        )
                    }
                }
                else -> textResponse(request, 404, "text/plain", "Not Found: $url")
            }
        }

        VidRiftProvider.sessionCollectorOverrideForTest = { embedUrl, route ->
            assertEquals("https://embed.vidrift.net/embed/movie/27205", embedUrl)
            assertEquals("movie/27205", route)
            VidRiftProvider.CollectedEmbedSession(
                embedMetaJson = """{"type":"movie","tmdbId":"27205"}""",
                subtitleTracksJson = """
                    [
                      {"file":"/api/subtitles/movie/27205/en","label":"English"},
                      {"file":"/api/subtitles/movie/27205/hi","label":"Hindi"}
                    ]
                """.trimIndent(),
                lanePayloads = mapOf(
                    "polaris" to """
                        {
                          "success": true,
                          "provider": "Polaris",
                          "maxRes": 1080,
                          "streams": [
                            {"url":"https://api.nexora728.top/polaris/master.m3u8","name":"Polaris Multi","type":"hls"}
                          ]
                        }
                    """.trimIndent(),
                    "lyra" to """
                        {
                          "success": true,
                          "provider": "Lyra",
                          "streams": [
                            {"url":"https://shedv455ess.com/lyra/en-1080.m3u8","name":"English","type":"hls","rungs":[{"height":1080}]},
                            {"url":"https://shedv455ess.com/lyra/hi-720.m3u8","name":"Hindi","type":"hls","rungs":[{"height":720}]},
                            {"url":"https://shedv455ess.com/lyra/ta-480.m3u8","name":"Tamil","type":"hls","rungs":[{"height":480}]}
                          ]
                        }
                    """.trimIndent(),
                    "orion" to """
                        {
                          "success": true,
                          "provider": "Orion · Hindi",
                          "maxRes": 480,
                          "streams": [
                            {"url":"/api/orion/movie/27205/master.m3u8","name":"Hindi","type":"hls"}
                          ]
                        }
                    """.trimIndent(),
                    "rigel" to """
                        {
                          "success": true,
                          "provider": "Rigel",
                          "maxRes": 1080,
                          "streams": [
                            {"url":"https://bcdnt.hakunaymatata.com/video/rigel-1080.mp4","name":"English","type":"mp4"}
                          ]
                        }
                    """.trimIndent()
                ),
                laneSubtitleLists = mapOf(
                    "orion" to """[{"url":"/api/orion/movie/27205/orion-hi.vtt","label":"Hindi (Orion)"}]"""
                )
            )
        }

        val emitted = java.util.concurrent.CopyOnWriteArrayList<StreamItem>()
        val streams = VidRiftProvider.extractStreams(
            tmdbId = 27205,
            title = "Inception",
            isTv = false,
            season = 1,
            episode = 1,
            originalLanguage = "en",
            onStreamFound = { emitted += it }
        )

        assertTrue("Expected non-empty streams, got ${streams.size}", streams.isNotEmpty())
        assertEquals(streams.size, emitted.size)

        // Polaris multi-audio master HLS with wrapped PNG segments
        val polaris = streams.firstOrNull { it.url.contains("nexora728.top/polaris/master.m3u8") }
        assertNotNull("Expected Polaris stream in $streams", polaris)
        assertEquals(StreamMediaType.HLS, polaris!!.mediaType)
        assertTrue(polaris.isMultiAudio)
        assertEquals("1080p", polaris.qualityBadge)
        assertTrue(polaris.audioLanguages.contains("en"))
        assertTrue(polaris.audioLanguages.contains("hi"))
        assertTrue(polaris.serverName.contains("1080p"))
        assertEquals("https://embed.vidrift.net/", polaris.headers["Referer"])
        assertEquals("same-origin", polaris.headers["Sec-Fetch-Site"])
        assertFalse(polaris.headers.containsKey("Origin"))

        // Lyra per-language streams
        assertTrue(
            streams.any {
                it.url.contains("shedv455ess.com/lyra/en-1080.m3u8") && it.qualityBadge == "1080p"
            }
        )
        assertTrue(
            streams.any {
                it.url.contains("shedv455ess.com/lyra/hi-720.m3u8") &&
                    it.serverName.contains("Hindi", ignoreCase = true)
            }
        )
        assertTrue(
            streams.any {
                it.url.contains("shedv455ess.com/lyra/ta-480.m3u8") &&
                    it.serverName.contains("Tamil", ignoreCase = true)
            }
        )

        // Orion Hindi stream + Orion VTT merged into subtitles
        val orion = streams.firstOrNull { it.url.contains("/api/orion/movie/27205/master.m3u8") }
        assertNotNull(orion)
        assertTrue(orion!!.serverName.contains("Hindi", ignoreCase = true))

        // Rigel direct MP4 without Referer
        val rigel = streams.firstOrNull { it.url.contains("hakunaymatata.com/video/rigel-1080.mp4") }
        assertNotNull("Rigel should pass when Referer is stripped", rigel)
        assertEquals(StreamMediaType.PROGRESSIVE, rigel!!.mediaType)
        assertTrue(rigel.isDirectFile)
        assertTrue(rigel.stripDefaultReferer)
        assertFalse(rigel.headers.containsKey("Referer"))

        // Subtitles attached to streams include both page-wide & Orion lane VTTs
        val allSubUrls = polaris.subtitles.map { it.url }.toSet()
        assertTrue(allSubUrls.contains("https://embed.vidrift.net/api/subtitles/movie/27205/en"))
        assertTrue(allSubUrls.contains("https://embed.vidrift.net/api/subtitles/movie/27205/hi"))
        assertTrue(
            "Expected orion-hi.vtt in subtitles=$allSubUrls (labels=${polaris.subtitles.map { "${it.language}:${it.label}" }})",
            allSubUrls.contains("https://embed.vidrift.net/api/orion/movie/27205/orion-hi.vtt")
        )
    }

    @Test
    fun extractStreams_tvShowUsesTvRouteHtmlFallbackAndOriginalLanguage() = runBlocking {
        VidRiftProvider.embedBaseUrlOverrideForTest = "https://embed.vidrift.net"
        VidRiftProvider.httpClientOverrideForTest = buildMockHttpClient { request ->
            val url = request.url.toString()
            when (url) {
                "https://maple6.darkbright6.top/tv/84773/index.m3u8" -> textResponse(
                    request,
                    200,
                    "application/vnd.apple.mpegurl",
                    """
                    #EXTM3U
                    #EXT-X-STREAM-INF:BANDWIDTH=3200000,RESOLUTION=1920x1080
                    https://maple6.darkbright6.top/tv/84773/1080p.m3u8
                    #EXT-X-STREAM-INF:BANDWIDTH=1500000,RESOLUTION=1280x720
                    https://maple6.darkbright6.top/tv/84773/720p.m3u8
                    """.trimIndent()
                )
                "https://maple6.darkbright6.top/tv/84773/1080p.m3u8" -> textResponse(
                    request,
                    200,
                    "application/vnd.apple.mpegurl",
                    """
                    #EXTM3U
                    #EXT-X-TARGETDURATION:6
                    #EXTINF:6.0,
                    https://pine6.n4yc7hs.top/tv/84773/seg0.m4s.jpg
                    """.trimIndent()
                )
                "https://pine6.n4yc7hs.top/tv/84773/seg0.m4s.jpg" -> bytesResponse(
                    request,
                    206,
                    "image/jpeg",
                    byteArrayOf(0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70)
                )
                else -> textResponse(request, 404, "text/plain", "Not Found")
            }
        }

        VidRiftProvider.sessionCollectorOverrideForTest = { embedUrl, route ->
            assertEquals("https://embed.vidrift.net/embed/tv/84773/2/1", embedUrl)
            assertEquals("tv/84773/2/1", route)
            // Leave embedMetaJson and subtitleTracksJson blank to test embedHtml balanced-JSON fallback
            VidRiftProvider.CollectedEmbedSession(
                embedHtml = """
                    <html><script>
                    var embedMeta = {"type":"tv","tmdbId":"84773","season":2,"episode":1};
                    var subtitleTracks = [{"file":"/api/subtitles/tv/84773/2/1/en","label":"English"},{"file":"/api/subtitles/tv/84773/2/1/hi","label":"Hindi"}];
                    </script></html>
                """.trimIndent(),
                lanePayloads = mapOf(
                    "bigbang" to """
                        {
                          "success": true,
                          "provider": "BigBang",
                          "streams": [
                            {"url":"https://maple6.darkbright6.top/tv/84773/index.m3u8","name":"Original","type":"hls"}
                          ]
                        }
                    """.trimIndent()
                )
            )
        }

        val streams = VidRiftProvider.extractStreams(
            tmdbId = 84773,
            title = "Mirzapur",
            isTv = true,
            season = 2,
            episode = 1,
            originalLanguage = "hi"
        )

        assertEquals(1, streams.size)
        val stream = streams.first()
        assertEquals("https://maple6.darkbright6.top/tv/84773/index.m3u8", stream.url)
        assertEquals("1080p", stream.qualityBadge)
        assertTrue(
            "Expected originalLanguage=hi to resolve Hindi audio/server label, got server=${stream.serverName}, audio=${stream.audioLanguages}",
            stream.serverName.contains("Hindi", ignoreCase = true) ||
                stream.audioLanguages.contains("hi")
        )
        assertTrue(stream.subtitles.any { it.url == "https://embed.vidrift.net/api/subtitles/tv/84773/2/1/en" })
        assertTrue(stream.subtitles.any { it.url == "https://embed.vidrift.net/api/subtitles/tv/84773/2/1/hi" })
    }

    @Test
    fun registryAndHealthInspector_recognizeVidRift() = runBlocking {
        assertTrue(StreamPreferencePolicy.DEFAULT_PROVIDER_ORDER.contains(VidRiftProvider.PROVIDER_ID))
        assertEquals("VidRift", RemoteJsProviderRunner.displayNameForProvider("vidrift"))

        VidRiftProvider.extractionOverrideForTest = { _, _, _, _, _ ->
            listOf(
                StreamItem(
                    url = "https://api.nexora728.top/polaris/master.m3u8",
                    mediaType = StreamMediaType.HLS,
                    providerId = "vidrift",
                    providerName = "VidRift",
                    serverName = "VidRift Polaris (Multi-Audio)",
                    qualityBadge = "1080p",
                    audioInfo = "Hindi + English",
                    audioLanguages = listOf("en", "hi"),
                    isMultiAudio = true
                )
            )
        }

        val report = ProviderHealthInspector.inspectSingleProvider("vidrift")
        assertEquals("vidrift", report.providerId)
        assertEquals(1, report.streamCount)
        assertTrue(report.status != ProviderHealthStatus.OFFLINE)

        val healthyReport = ProviderHealthInspector.evaluateExtractedStreams(
            providerId = "vidrift",
            streams = VidRiftProvider.extractStreams(27205, "Inception", false, 1, 1),
            timedOut = false,
            errorMessage = null,
            cdnProbe = { stream ->
                StreamFastArbiter.ProbeResult(
                    stream = stream,
                    isHealthy = true,
                    latencyMs = 42L
                )
            }
        )
        assertEquals(ProviderHealthStatus.HEALTHY, healthyReport.status)
        assertEquals("vidrift", healthyReport.providerId)
        assertEquals(1, healthyReport.streamCount)
    }

    @Test
    fun extractStreams_warmCookieReusesFastHttpWithoutWebViewAndEmitsProgressively() = runBlocking {
        VidRiftProvider.embedBaseUrlOverrideForTest = "https://embed.vidrift.net"
        VidRiftProvider.siteBaseUrlOverrideForTest = "https://vidrift.net"
        VidRiftProvider.cookieProviderForTest = { "cf_clearance=warm_token_123" }

        VidRiftProvider.httpClientOverrideForTest = buildMockHttpClient { request ->
            val url = request.url.toString()
            when {
                url == "https://embed.vidrift.net/embed/movie/27205" -> textResponse(
                    request,
                    200,
                    "text/html",
                    """
                    <html><script>
                    var embedMeta = {"type":"movie","tmdbId":"27205","playbackToken":"tok_fast_99"};
                    var subtitleTracks = [{"file":"/api/subtitles/movie/27205/en","label":"English"}];
                    </script></html>
                    """.trimIndent()
                )
                url.contains("/api/source/movie/27205") && url.contains("provider=polaris") -> textResponse(
                    request,
                    200,
                    "application/json",
                    """
                    {
                      "success": true,
                      "provider": "Polaris",
                      "streams": [
                        {"url":"https://api.nexora728.top/fast/master.m3u8","name":"English","type":"hls","rungs":[{"height":1080}]}
                      ]
                    }
                    """.trimIndent()
                )
                url.contains("/api/source/movie/27205") && url.contains("provider=orion") -> {
                    // Simulate slow secondary lane taking 700ms; fast stream should already emit before it finishes
                    Thread.sleep(700L)
                    textResponse(
                        request,
                        200,
                        "application/json",
                        """
                        {
                          "success": true,
                          "provider": "Orion · Hindi",
                          "streams": [
                            {"url":"https://embed.vidrift.net/api/orion/slow/master.m3u8","name":"Hindi","type":"hls","rungs":[{"height":480}]}
                          ]
                        }
                        """.trimIndent()
                    )
                }
                url.contains("/api/source/movie/27205") -> textResponse(request, 200, "application/json", """{"success":false}""")
                url == "https://api.nexora728.top/fast/master.m3u8" -> textResponse(
                    request,
                    200,
                    "application/vnd.apple.mpegurl",
                    "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=3000000,RESOLUTION=1920x1080\nhttps://api.nexora728.top/fast/1080p.m3u8"
                )
                url == "https://api.nexora728.top/fast/1080p.m3u8" -> textResponse(
                    request,
                    200,
                    "application/vnd.apple.mpegurl",
                    "#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6.0,\nhttps://aquoria547.site/fast/001.png"
                )
                url == "https://aquoria547.site/fast/001.png" -> bytesResponse(
                    request,
                    206,
                    "image/png",
                    byteArrayOf(0x47, 0x40, 0x11, 0x10)
                )
                url == "https://embed.vidrift.net/api/orion/slow/master.m3u8" -> textResponse(
                    request,
                    200,
                    "application/vnd.apple.mpegurl",
                    "#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6.0,\nhttps://embed.vidrift.net/api/orion/slow/001.ts"
                )
                url == "https://embed.vidrift.net/api/orion/slow/001.ts" -> bytesResponse(
                    request,
                    206,
                    "video/mp2t",
                    byteArrayOf(0x47, 0x40, 0x11, 0x10)
                )
                else -> textResponse(request, 404, "text/plain", "Not Found")
            }
        }

        val emissionTimesMs = java.util.Collections.synchronizedList(mutableListOf<Long>())
        val startNs = System.nanoTime()
        val streams = VidRiftProvider.extractStreams(
            tmdbId = 27205,
            title = "Inception",
            isTv = false,
            season = 1,
            episode = 1,
            onStreamFound = {
                emissionTimesMs += (System.nanoTime() - startNs) / 1_000_000L
            }
        )

        assertEquals(2, streams.size)
        assertEquals(2, emissionTimesMs.size)
        assertTrue(
            "Expected fast Polaris stream to emit before 700ms slow Orion lane finished; timings=$emissionTimesMs",
            emissionTimesMs.first() < 550L
        )
    }

    private fun buildMockHttpClient(handler: (okhttp3.Request) -> Response): OkHttpClient {
        return OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain -> handler(chain.request()) })
            .build()
    }

    private fun textResponse(
        request: okhttp3.Request,
        code: Int,
        contentType: String,
        body: String
    ): Response {
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "Error")
            .body(body.toResponseBody(contentType.toMediaType()))
            .build()
    }

    private fun bytesResponse(
        request: okhttp3.Request,
        code: Int,
        contentType: String,
        bytes: ByteArray
    ): Response {
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "Error")
            .body(bytes.toResponseBody(contentType.toMediaType()))
            .build()
    }
}
