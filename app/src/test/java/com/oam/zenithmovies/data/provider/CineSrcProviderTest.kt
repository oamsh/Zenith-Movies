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

class CineSrcProviderTest {

    @Before
    fun setUp() {
        CineSrcProvider.resetForTest()
    }

    @After
    fun tearDown() {
        CineSrcProvider.resetForTest()
    }

    @Test
    fun buildEmbedUrl_formatsMovieAndTvRoutesExactly() {
        assertEquals(
            "https://cinesrc.st/embed/movie/1084242",
            CineSrcProvider.buildEmbedUrl("https://cinesrc.st/", 1084242, isTv = false, season = 1, episode = 1)
        )
        assertEquals(
            "https://cinesrc.st/embed/tv/1396?s=1&e=1",
            CineSrcProvider.buildEmbedUrl("https://cinesrc.st/", 1396, isTv = true, season = 1, episode = 1)
        )
    }

    @Test
    fun parseDecryptedProviderJson_extractsSourcesQualitiesAndBuiltinCaptions() {
        val raw = """
            {
              "url": [
                {"source": "1080p", "url": "https://cdn.example/1080p.mp4", "height": 1080},
                {"source": "HLS", "url": "https://nebula.bright67.online/hls/uuid/master.m3u8"}
              ],
              "captions": [
                {
                  "id": "sub-1",
                  "url": "https://subs.bright67.online/c/abc/id/1?format=srt",
                  "language": "en",
                  "display": "English",
                  "format": "srt",
                  "forced": false
                },
                {
                  "id": "sub-2",
                  "url": "https://subs.bright67.online/c/abc/id/2?format=srt",
                  "language": "hi",
                  "display": "Hindi",
                  "format": "srt",
                  "forced": true
                }
              ]
            }
        """.trimIndent()

        val parsed = CineSrcProvider.parseDecryptedProviderJson("nebula", raw, "https://cinesrc.st")
        assertNotNull(parsed)
        assertEquals("nebula", parsed!!.serverId)
        assertEquals(2, parsed.sources.size)
        assertEquals(1080, parsed.sources[0].declaredHeight)
        assertEquals("https://nebula.bright67.online/hls/uuid/master.m3u8", parsed.sources[1].url)
        assertEquals(2, parsed.captions.size)
        assertEquals("en", parsed.captions[0].language)
        assertTrue(parsed.captions[1].label!!.contains("Forced"))
    }

    @Test
    fun parseSubtitleJsonResponse_capsPerLanguageAndPrioritizesCommonLanguages() {
        val raw = """
            {
              "subtitles": [
                {"url": "https://subs.bright67.online/vi.srt", "language": "vi", "display": "Vietnamese", "format": "srt"},
                {"url": "https://subs.bright67.online/en1.srt", "language": "en", "display": "English", "format": "srt"},
                {"url": "https://subs.bright67.online/en2.srt", "language": "en", "display": "English", "format": "srt"},
                {"url": "https://subs.bright67.online/en3.srt", "language": "en", "display": "English", "format": "srt"},
                {"url": "https://subs.bright67.online/en4.srt", "language": "en", "display": "English", "format": "srt"},
                {"url": "https://subs.bright67.online/hi1.srt", "language": "hi", "display": "Hindi", "format": "srt"}
              ]
            }
        """.trimIndent()

        val subs = CineSrcProvider.parseSubtitleJsonResponse(raw, "https://cinesrc.st")
        assertEquals(3, subs.count { it.language == "en" })
        assertTrue(subs.any { it.language == "hi" })
        val firstEn = subs.indexOfFirst { it.language == "en" }
        val viIdx = subs.indexOfFirst { it.language == "vi" }
        assertTrue(firstEn in 0 until viIdx)
    }

    @Test
    fun extractStreams_movieVerifiesWrappedImageHlsMultiAudioServersAndSubtitles() = runBlocking {
        CineSrcProvider.baseUrlOverrideForTest = "https://cinesrc.st"
        CineSrcProvider.subtitleBaseUrlOverrideForTest = "https://subs.bright67.online"
        CineSrcProvider.httpClientOverrideForTest = buildMockHttpClient { request ->
            val url = request.url.toString()
            when (url) {
                "https://subs.bright67.online/search?id=1084242" -> textResponse(
                    request,
                    200,
                    "application/json",
                    """
                    [
                      {"url":"https://subs.bright67.online/r2/get/subtitles/tt26443597/en/en1.srt","language":"en","display":"English","format":"srt"},
                      {"url":"https://subs.bright67.online/r2/get/subtitles/tt26443597/hi/hi1.srt","language":"hi","display":"Hindi","format":"srt"}
                    ]
                    """.trimIndent()
                )
                "https://nebula.bright67.online/hls/0b1872b0/master.m3u8" -> textResponse(
                    request,
                    200,
                    "image/jpeg",
                    """
                    #EXTM3U
                    #EXT-X-VERSION:3
                    #EXT-X-STREAM-INF:BANDWIDTH=4692000,RESOLUTION=1920x1080,NAME="1080p"
                    1080p/playlist.jpg
                    #EXT-X-STREAM-INF:BANDWIDTH=2628000,RESOLUTION=1280x720,NAME="720p"
                    720p/playlist.jpg
                    """.trimIndent()
                )
                "https://nebula.bright67.online/hls/0b1872b0/1080p/playlist.jpg" -> textResponse(
                    request,
                    200,
                    "image/jpeg",
                    """
                    #EXTM3U
                    #EXT-X-VERSION:7
                    #EXT-X-TARGETDURATION:10
                    #EXT-X-MAP:URI="init.mp4"
                    #EXTINF:10.0,
                    playlist_000.jpg
                    """.trimIndent()
                )
                "https://nebula.bright67.online/hls/0b1872b0/1080p/init.mp4" -> bytesResponse(
                    request,
                    206,
                    "video/mp4",
                    byteArrayOf(0x00, 0x00, 0x00, 0x1C, 0x66, 0x74, 0x79, 0x70, 0x69, 0x73, 0x6F, 0x35)
                )
                "https://paris.cdn.example/hls/master.m3u8" -> textResponse(
                    request,
                    200,
                    "application/vnd.apple.mpegurl",
                    """
                    #EXTM3U
                    #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="French",LANGUAGE="fr",DEFAULT=YES,URI="fr.m3u8"
                    #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="English",LANGUAGE="en",DEFAULT=NO,URI="en.m3u8"
                    #EXT-X-STREAM-INF:BANDWIDTH=2600000,RESOLUTION=1280x720,AUDIO="aud"
                    720p.m3u8
                    """.trimIndent()
                )
                "https://paris.cdn.example/hls/720p.m3u8" -> textResponse(
                    request,
                    200,
                    "application/vnd.apple.mpegurl",
                    "#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6.0,\nseg0.ts"
                )
                "https://paris.cdn.example/hls/seg0.ts" -> bytesResponse(
                    request,
                    206,
                    "video/mp2t",
                    byteArrayOf(0x47, 0x40, 0x11, 0x10)
                )
                else -> textResponse(request, 404, "text/plain", "Not Found: $url")
            }
        }

        CineSrcProvider.sessionCollectorOverrideForTest = { embedUrl, isTv, _, _ ->
            assertEquals("https://cinesrc.st/embed/movie/1084242", embedUrl)
            assertFalse(isTv)
            CineSrcProvider.CollectedCineSrcSession(
                payloads = listOf(
                    CineSrcProvider.parseDecryptedProviderJson(
                        "nebula",
                        """
                        {
                          "url": [{"source": "HLS", "url": "https://nebula.bright67.online/hls/0b1872b0/master.m3u8"}],
                          "captions": [{"url": "https://subs.bright67.online/c/builtin/en.srt", "language": "en", "display": "English (Built-in)", "format": "srt"}]
                        }
                        """.trimIndent(),
                        "https://cinesrc.st"
                    )!!,
                    CineSrcProvider.parseDecryptedProviderJson(
                        "paris",
                        """
                        {
                          "url": [{"source": "HLS", "url": "https://paris.cdn.example/hls/master.m3u8"}]
                        }
                        """.trimIndent(),
                        "https://cinesrc.st"
                    )!!
                )
            )
        }

        val emitted = java.util.concurrent.CopyOnWriteArrayList<StreamItem>()
        val streams = CineSrcProvider.extractStreams(
            tmdbId = 1084242,
            title = "Zootopia 2",
            isTv = false,
            season = 1,
            episode = 1,
            originalLanguage = "en",
            onStreamFound = { emitted += it }
        )

        assertEquals("Got streams: ${streams.map { "${it.serverName}|${it.url}" }}", 2, streams.size)
        assertEquals("Got emitted: ${emitted.map { "${it.serverName}|${it.url}" }}", 2, emitted.size)

        val nebula = streams.first()
        assertTrue(nebula.serverName.contains("Nebula"))
        assertTrue(nebula.serverName.contains("1080p"))
        assertEquals("1080p", nebula.qualityBadge)
        assertEquals(StreamMediaType.HLS, nebula.mediaType)
        assertEquals("https://cinesrc.st", nebula.headers["Origin"])
        assertEquals("https://cinesrc.st/", nebula.headers["Referer"])
        assertTrue(nebula.subtitles.any { it.url == "https://subs.bright67.online/c/builtin/en.srt" })
        assertTrue(nebula.subtitles.any { it.url == "https://subs.bright67.online/r2/get/subtitles/tt26443597/en/en1.srt" })
        assertTrue(nebula.subtitles.any { it.url == "https://subs.bright67.online/r2/get/subtitles/tt26443597/hi/hi1.srt" })

        val paris = streams[1]
        assertTrue(paris.serverName.contains("Paris"))
        assertTrue(paris.isMultiAudio)
        assertTrue(paris.audioLanguages.contains("fr"))
        assertTrue(paris.audioLanguages.contains("en"))
        assertEquals("720p", paris.qualityBadge)
    }

    @Test
    fun extractStreams_tvShowUsesTvQueryRouteAndProgressiveFallback() = runBlocking {
        CineSrcProvider.baseUrlOverrideForTest = "https://cinesrc.st"
        CineSrcProvider.subtitleBaseUrlOverrideForTest = "https://subs.bright67.online"
        CineSrcProvider.httpClientOverrideForTest = buildMockHttpClient { request ->
            val url = request.url.toString()
            when (url) {
                "https://subs.bright67.online/search?id=1396&season=1&episode=1" -> textResponse(
                    request,
                    200,
                    "application/json",
                    """[{"url":"https://subs.bright67.online/tv/1396-en.srt","language":"en","display":"English","format":"srt"}]"""
                )
                "https://cdn.example/breaking-bad-1080.mp4" -> bytesResponse(
                    request,
                    206,
                    "video/mp4",
                    byteArrayOf(0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70)
                )
                "https://cdn.example/breaking-bad-720.mp4" -> bytesResponse(
                    request,
                    206,
                    "video/mp4",
                    byteArrayOf(0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70)
                )
                else -> textResponse(request, 404, "text/plain", "Not Found")
            }
        }

        CineSrcProvider.sessionCollectorOverrideForTest = { embedUrl, isTv, s, e ->
            assertEquals("https://cinesrc.st/embed/tv/1396?s=1&e=1", embedUrl)
            assertTrue(isTv)
            assertEquals(1, s)
            assertEquals(1, e)
            CineSrcProvider.CollectedCineSrcSession(
                payloads = listOf(
                    CineSrcProvider.parseDecryptedProviderJson(
                        "light",
                        """
                        {
                          "url": [
                            {"source": "1080p", "url": "https://cdn.example/breaking-bad-1080.mp4", "height": 1080},
                            {"source": "720p", "url": "https://cdn.example/breaking-bad-720.mp4", "height": 720}
                          ]
                        }
                        """.trimIndent(),
                        "https://cinesrc.st"
                    )!!
                )
            )
        }

        val streams = CineSrcProvider.extractStreams(
            tmdbId = 1396,
            title = "Breaking Bad",
            isTv = true,
            season = 1,
            episode = 1
        )

        assertEquals(2, streams.size)
        assertEquals("1080p", streams[0].qualityBadge)
        assertEquals("720p", streams[1].qualityBadge)
        assertTrue(streams[0].subtitles.any { it.url == "https://subs.bright67.online/tv/1396-en.srt" })
    }

    @Test
    fun registryAndHealthInspector_recognizeCineSrc() = runBlocking {
        assertTrue(StreamPreferencePolicy.DEFAULT_PROVIDER_ORDER.contains(CineSrcProvider.PROVIDER_ID))
        assertEquals("CineSrc", RemoteJsProviderRunner.displayNameForProvider("cinesrc"))

        CineSrcProvider.extractionOverrideForTest = { _, _, _, _, _ ->
            listOf(
                StreamItem(
                    url = "https://nebula.bright67.online/hls/uuid/master.m3u8",
                    mediaType = StreamMediaType.HLS,
                    providerId = "cinesrc",
                    providerName = "CineSrc",
                    serverName = "CineSrc Nebula · 1080p/720p",
                    qualityBadge = "1080p"
                )
            )
        }

        val report = ProviderHealthInspector.evaluateExtractedStreams(
            providerId = "cinesrc",
            streams = CineSrcProvider.extractStreams(1084242, "Zootopia 2", false, 1, 1),
            timedOut = false,
            errorMessage = null,
            cdnProbe = { stream ->
                StreamFastArbiter.ProbeResult(stream = stream, isHealthy = true, latencyMs = 35L)
            }
        )
        assertEquals(ProviderHealthStatus.HEALTHY, report.status)
        assertEquals("cinesrc", report.providerId)
        assertEquals(1, report.streamCount)
    }

    @Test
    fun networkCaptureHelpers_acceptAllCineSrcFormatsRejectAudioAndInferServers() {
        assertTrue(
            CineSrcProvider.isCapturableStreamNetworkUrl("https://nebula.bright67.online/hls/uuid/master.m3u8")
        )
        assertTrue(
            CineSrcProvider.isCapturableStreamNetworkUrl("https://nova-ams-edge02.bright67.online/stream/m3u8?d=abc&h=def")
        )
        assertTrue(
            CineSrcProvider.isCapturableStreamNetworkUrl("https://cinesrc.st/api/playlist/token.m3u8")
        )
        assertTrue(
            CineSrcProvider.isCapturableStreamNetworkUrl("https://cdn.example/video/1080p.mp4?token=abc")
        )
        assertFalse(
            CineSrcProvider.isCapturableStreamNetworkUrl("https://lightspeed.st/hls/uuid/2/audio-hi/playlist.m3u8")
        )
        assertFalse(
            CineSrcProvider.isCapturableStreamNetworkUrl("https://nebula.bright67.online/hls/uuid/1080p/playlist.jpg")
        )
        assertFalse(
            CineSrcProvider.isCapturableStreamNetworkUrl("https://lightspeed.st/hls/uuid/2/1080p/init.png")
        )
        assertFalse(
            CineSrcProvider.isCapturableStreamNetworkUrl("https://nebula.bright67.online/hls/uuid/1080p/init.mp4")
        )
        assertFalse(
            CineSrcProvider.isCapturableStreamNetworkUrl("https://subs.bright67.online/r2/get/subtitles/en.srt")
        )
        assertFalse(
            CineSrcProvider.isCapturableStreamNetworkUrl("https://doubleclick.net/ads/master.m3u8")
        )

        assertTrue(
            CineSrcProvider.isChildVariantPlaylistUrl("https://lightspeed.st/hls/uuid/2/1080p/playlist.m3u8")
        )
        assertFalse(
            CineSrcProvider.isChildVariantPlaylistUrl("https://lightspeed.st/hls/uuid/2/master.m3u8")
        )
        assertFalse(
            CineSrcProvider.isChildVariantPlaylistUrl("https://nova-ams-edge02.bright67.online/stream/m3u8?d=abc")
        )

        assertTrue(CineSrcProvider.EXTRA_PROBE_SERVERS.containsAll(listOf("light", "thunder", "comet", "wave", "tempest", "paris", "brisa")))
        assertEquals("nebula", CineSrcProvider.inferServerIdFromStreamUrl("https://nebula.bright67.online/hls/1/master.m3u8"))
        assertEquals("nova", CineSrcProvider.inferServerIdFromStreamUrl("https://nova-ams-edge01.bright67.online/stream/m3u8?d=1"))
        assertEquals("paris", CineSrcProvider.inferServerIdFromStreamUrl("https://paris-cdn.example/stream/master.m3u8"))
        assertEquals("brisa", CineSrcProvider.inferServerIdFromStreamUrl("https://brisa.example/video.m3u8"))
        assertEquals("light", CineSrcProvider.inferServerIdFromStreamUrl("https://lightspeed.st/hls/1/master.m3u8"))
        assertEquals("nebula", CineSrcProvider.inferServerIdFromStreamUrl("https://unknown-cdn.example/master.m3u8"))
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
