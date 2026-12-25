package com.oam.zenithmovies.data.provider

import androidx.media3.common.MimeTypes
import com.oam.zenithmovies.data.repository.StreamPreferencePolicy
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import kotlinx.coroutines.runBlocking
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

class ZenoxProviderTest {

    @Before
    fun setUp() {
        MultiProviderResolver.clearAllEmbedProbeStateForTest()
        ZenoxProvider.resetForTest()
        ProviderHealthInspector.resetForTest()
    }

    @After
    fun tearDown() {
        MultiProviderResolver.clearAllEmbedProbeStateForTest()
        ZenoxProvider.resetForTest()
        ProviderHealthInspector.resetForTest()
    }

    private fun buildResponse(
        req: Request,
        code: Int,
        body: ByteArray,
        contentType: String
    ): Response = Response.Builder()
        .request(req)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("OK")
        .body(body.toResponseBody(contentType.toMediaType()))
        .build()

    @Test
    fun zenoxExtractsArke4kIrisAes128AnigatoMultiAudioCynevaAndMovixCleanly() = runBlocking {
        val mpegTsBytes = ByteArray(188).also {
            it[0] = 0x47
            it[3] = 0x10
        }
        val isobmffStyp = ByteArray(32).also {
            it[3] = 0x18
            it[4] = 's'.code.toByte(); it[5] = 't'.code.toByte(); it[6] = 'y'.code.toByte(); it[7] = 'p'.code.toByte()
        }
        val isobmffFtyp = ByteArray(32).also {
            it[3] = 0x18
            it[4] = 'f'.code.toByte(); it[5] = 't'.code.toByte(); it[6] = 'y'.code.toByte(); it[7] = 'p'.code.toByte()
        }
        val webpBytes = "RIFF\u0040\u0000\u0000\u0000WEBPVP8X".toByteArray(Charsets.ISO_8859_1)
        val aesKey16 = ByteArray(16) { (it + 1).toByte() }
        val aesCiphertext = ByteArray(64) { 0x5A }

        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                when {
                    // 1. StreamStart Arke (4K HEVC + 1080p + 720p + 360p + separate AUDIO tracks + VTT sub)
                    url == "https://ss.mock/Arke/movie/299534" -> {
                        val json = """
                            {
                              "subtitles": [{"url": "https://cdn.ss.mock/arke_en.vtt", "lang": "English", "langCode": "en", "label": "en"}],
                              "providers": [{"provider": "p0", "sources": [{"url": "https://cdn.ss.mock/arke/master.m3u8", "language": "English", "type": "hls", "quality": "auto"}]}]
                            }
                        """.trimIndent()
                        buildResponse(req, 200, json.toByteArray(), "application/json")
                    }
                    url == "https://cdn.ss.mock/arke/master.m3u8" -> {
                        val m3u = """
                            #EXTM3U
                            #EXT-X-VERSION:7
                            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="ENGLISH 7.1",LANGUAGE="en",DEFAULT=YES,URI="https://cdn.ss.mock/arke/a0.m3u8"
                            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="Commentary",LANGUAGE="en",DEFAULT=NO,URI="https://cdn.ss.mock/arke/a1.m3u8"
                            #EXT-X-STREAM-INF:BANDWIDTH=853000,RESOLUTION=640x360,AUDIO="audio"
                            https://cdn.ss.mock/arke/360.m3u8
                            #EXT-X-STREAM-INF:BANDWIDTH=29128000,RESOLUTION=3840x2160,AUDIO="audio"
                            https://cdn.ss.mock/arke/2160.m3u8
                        """.trimIndent()
                        buildResponse(req, 200, m3u.toByteArray(), "application/vnd.apple.mpegurl")
                    }
                    url == "https://cdn.ss.mock/arke/2160.m3u8" -> {
                        val m3u = "#EXTM3U\n#EXT-X-MAP:URI=\"init.mp4\"\n#EXTINF:4.0,\nseg0.m4s"
                        buildResponse(req, 200, m3u.toByteArray(), "application/vnd.apple.mpegurl")
                    }
                    url == "https://cdn.ss.mock/arke/init.mp4" -> buildResponse(req, 206, isobmffStyp, "video/mp4")

                    // 2. StreamStart Iris (AES-128 multi-audio Italian+English + HLS subtitle playlists excluded from external subs)
                    url == "https://ss.mock/Iris/movie/299534" -> {
                        val json = """{"providers":[{"provider":"p0","sources":[{"url":"https://cdn.ss.mock/iris/master.m3u8","language":"Italian + English","type":"hls"}]}]}"""
                        buildResponse(req, 200, json.toByteArray(), "application/json")
                    }
                    url == "https://cdn.ss.mock/iris/master.m3u8" -> {
                        val m3u = """
                            #EXTM3U
                            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="Italian",DEFAULT=YES,LANGUAGE="ita",URI="/Cffi-stream/m?t=ita"
                            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="English",DEFAULT=NO,LANGUAGE="eng",URI="/Cffi-stream/m?t=eng"
                            #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",NAME="English [CC]",LANGUAGE="eng",URI="/Cffi-stream/m?t=sub_en"
                            #EXT-X-STREAM-INF:BANDWIDTH=1800000,RESOLUTION=1280x720,AUDIO="audio",SUBTITLES="subs"
                            https://cdn.ss.mock/iris/720.m3u8
                        """.trimIndent()
                        buildResponse(req, 200, m3u.toByteArray(), "application/vnd.apple.mpegurl")
                    }
                    url == "https://cdn.ss.mock/iris/720.m3u8" -> {
                        val m3u = "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"https://cdn.ss.mock/iris/key.bin\"\n#EXTINF:8.0,\nhttps://cdn.ss.mock/iris/seg0.ts"
                        buildResponse(req, 200, m3u.toByteArray(), "application/vnd.apple.mpegurl")
                    }
                    url == "https://cdn.ss.mock/iris/key.bin" -> buildResponse(req, 200, aesKey16, "application/octet-stream")
                    url == "https://cdn.ss.mock/iris/seg0.ts" -> buildResponse(req, 206, aesCiphertext, "video/mp2t")

                    // 3. Anigato (Orion multi-audio Hindi/Telugu/Tamil/English + Server 1 ftypiso6 disguised as image/jpeg + Flash MP4 + subs)
                    url == "https://ani.mock/api/cinema/stream/tmdb-299534?type=movie" -> {
                        val json = """
                            {
                              "streams": [
                                {"serverName":"Orion","quality":"1080p","url":"https://vum.mock/orion/index.m3u8","isM3U8":true,"subtitles":[]},
                                {"serverName":"Server 1","quality":"1080p","url":"https://tns.mock/master.m3u8","isM3U8":true,"subtitles":[]},
                                {"serverName":"Flash","quality":"480p","url":"https://tns.mock/480.mp4","isM3U8":false,"qualities":[{"label":"480p","url":"https://tns.mock/480.mp4"}],"subtitles":[]}
                              ]
                            }
                        """.trimIndent()
                        buildResponse(req, 200, json.toByteArray(), "application/json")
                    }
                    url == "https://ani.mock/api/cinema/subtitles/tmdb-299534?type=movie" -> {
                        val json = """
                            {
                              "subtitles": [
                                {"url":"/api/cinema/subtitle-file?u=en1","lang":"en","label":"English","type":"srt"},
                                {"url":"/api/cinema/subtitle-file?u=hi1","lang":"hi","label":"Hindi","type":"srt"}
                              ]
                            }
                        """.trimIndent()
                        buildResponse(req, 200, json.toByteArray(), "application/json")
                    }
                    url == "https://vum.mock/orion/index.m3u8" -> {
                        val m3u = """
                            #EXTM3U
                            #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",NAME="English",LANGUAGE="eng",URI="subtitles_english.m3u8"
                            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aac",LANGUAGE="hin",NAME="Hindi",URI="audio_hindi.m3u8"
                            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aac",LANGUAGE="tel",NAME="Telugu",URI="audio_telugu.m3u8"
                            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aac",LANGUAGE="tam",NAME="Tamil",URI="audio_tamil.m3u8"
                            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aac",LANGUAGE="eng",NAME="English",URI="audio_english.m3u8"
                            #EXT-X-STREAM-INF:BANDWIDTH=1000000,RESOLUTION=1920x1080,AUDIO="aac",SUBTITLES="subs"
                            video_main.m3u8
                        """.trimIndent()
                        buildResponse(req, 200, m3u.toByteArray(), "application/vnd.apple.mpegurl")
                    }
                    url == "https://vum.mock/orion/video_main.m3u8" -> buildResponse(req, 200, "#EXTM3U\n#EXTINF:6.0,\nseg0.ts".toByteArray(), "application/vnd.apple.mpegurl")
                    url == "https://vum.mock/orion/seg0.ts" -> buildResponse(req, 206, mpegTsBytes, "video/mp2t")
                    url == "https://tns.mock/master.m3u8" -> buildResponse(req, 200, "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=4692000,RESOLUTION=1920x1080\nvideo.m3u8".toByteArray(), "application/vnd.apple.mpegurl")
                    url == "https://tns.mock/video.m3u8" -> buildResponse(req, 200, "#EXTM3U\n#EXT-X-MAP:URI=\"init.mp4.jpeg\"\n#EXTINF:10.0,\nseg0.m4s.jpeg".toByteArray(), "application/vnd.apple.mpegurl")
                    url == "https://tns.mock/init.mp4.jpeg" -> buildResponse(req, 206, isobmffFtyp, "image/jpeg")
                    url == "https://tns.mock/480.mp4" -> buildResponse(req, 206, isobmffFtyp, "video/mp4")

                    // 4. Cyneva (VPN84 passes, VidRock Astra WebP fails, Albania label fixed from lang="en")
                    url == "https://cy.mock/api/v1/streams/movie/299534" -> {
                        val json = """
                            {
                              "sources": [
                                {"providerId":"vpn84","serverName":"VPN84 1080p","url":"/api/v1/proxy/hls/ok?token=1","quality":"1080p"},
                                {"providerId":"vidrock","serverName":"VidRock Astra (1080p)","url":"/api/v1/proxy/hls/webp?token=2","quality":"1080p"}
                              ],
                              "subtitles": [
                                {"lang":"en","label":"Albanian","url":"/api/v1/proxy/subtitle?t=sq","format":"vtt"}
                              ]
                            }
                        """.trimIndent()
                        buildResponse(req, 200, json.toByteArray(), "application/json")
                    }
                    url == "https://cy.mock/api/v1/proxy/hls/ok?token=1" -> buildResponse(req, 200, "#EXTM3U\n#EXTINF:6.0,\nhttps://cy.mock/seg_ok.ts".toByteArray(), "application/vnd.apple.mpegurl")
                    url == "https://cy.mock/seg_ok.ts" -> buildResponse(req, 206, mpegTsBytes, "video/mp2t")
                    url == "https://cy.mock/api/v1/proxy/hls/webp?token=2" -> buildResponse(req, 200, "#EXTM3U\n#EXTINF:6.0,\nhttps://cy.mock/seg_webp.webp".toByteArray(), "application/vnd.apple.mpegurl")
                    url == "https://cy.mock/seg_webp.webp" -> buildResponse(req, 206, webpBytes, "image/webp")

                    // 5. Movix Purstream (multi-audio fr+en)
                    url == "https://mx.mock/api/purstream/movie/299534/stream" -> {
                        val json = """{"sources":[{"url":"https://fp.mock/mv/master.m3u8","name":"pulse | 1080p | MULTI","format":"m3u8"}]}"""
                        buildResponse(req, 200, json.toByteArray(), "application/json")
                    }
                    url == "https://fp.mock/mv/master.m3u8" -> {
                        val m3u = """
                            #EXTM3U
                            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="Français",DEFAULT=YES,LANGUAGE="fr",URI="audio_fr/playlist.m3u8"
                            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="English",DEFAULT=NO,LANGUAGE="en",URI="audio_en/playlist.m3u8"
                            #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",NAME="Français",LANGUAGE="fre",URI="subs_fre.vtt"
                            #EXT-X-STREAM-INF:BANDWIDTH=3000000,RESOLUTION=1280x720,AUDIO="audio",SUBTITLES="subs"
                            720p/playlist.m3u8
                        """.trimIndent()
                        buildResponse(req, 200, m3u.toByteArray(), "application/vnd.apple.mpegurl")
                    }
                    url == "https://fp.mock/mv/720p/playlist.m3u8" -> buildResponse(req, 200, "#EXTM3U\n#EXTINF:10.0,\nseg0.ts".toByteArray(), "application/vnd.apple.mpegurl")
                    url == "https://fp.mock/mv/720p/seg0.ts" -> buildResponse(req, 206, mpegTsBytes, "video/mp2t")

                    else -> buildResponse(req, 404, ByteArray(0), "text/plain")
                }
            }
            .build()

        ZenoxProvider.httpClientOverrideForTest = mockClient
        ZenoxProvider.streamStartBaseUrlOverrideForTest = "https://ss.mock"
        ZenoxProvider.anigatoBaseUrlOverrideForTest = "https://ani.mock"
        ZenoxProvider.cynevaBaseUrlOverrideForTest = "https://cy.mock"
        ZenoxProvider.movixBaseUrlOverrideForTest = "https://mx.mock"
        ZenoxProvider.playApiBaseUrlOverrideForTest = "https://pa.mock"
        ZenoxProvider.movenerdsBaseUrlOverrideForTest = "https://mn.mock"

        val streams = ZenoxProvider.extractStreams(
            tmdbId = 299534,
            title = "Avengers: Endgame",
            isTv = false
        )

        // Arke (4K master kept for multi-audio), Iris (720p AES-128), Anigato Orion (1080p multi-audio),
        // Anigato Server 1 (1080p ftypiso6 disguised jpeg), Anigato Flash (480p mp4), Cyneva VPN84 (1080p), Movix Pulse (720p)
        val arke = streams.firstOrNull { it.serverName == "Zenox Arke" }
        assertNotNull(arke)
        assertEquals("4K", arke!!.qualityBadge)
        assertEquals("https://cdn.ss.mock/arke/master.m3u8", arke.url)
        assertTrue(arke.isMultiAudio)

        val iris = streams.firstOrNull { it.serverName == "Zenox Iris" }
        assertNotNull(iris)
        assertEquals(listOf("it", "en"), iris!!.audioLanguages)
        assertTrue(iris.isMultiAudio)
        // Must NOT inject /Cffi-stream/m subtitle playlists as TEXT_VTT external subtitles
        assertFalse(iris.subtitles.any { it.url.contains("/Cffi-stream/m") })

        val orion = streams.firstOrNull { it.serverName == "Zenox Orion" }
        assertNotNull(orion)
        assertEquals("1080p", orion!!.qualityBadge)
        assertEquals(listOf("hi", "te", "ta", "en"), orion.audioLanguages)
        assertTrue(orion.isMultiAudio)
        assertEquals(2, orion.subtitles.size)
        assertTrue(orion.subtitles.all { it.url.startsWith("https://ani.mock/api/cinema/subtitle-file") && it.mimeType == MimeTypes.TEXT_VTT })
        assertFalse(orion.subtitles.any { it.url.endsWith("subtitles_english.m3u8") })

        val server1 = streams.firstOrNull { it.serverName == "Zenox Server 1" }
        assertNotNull(server1)
        assertEquals("1080p", server1!!.qualityBadge)

        val flash = streams.firstOrNull { it.serverName == "Zenox Flash" }
        assertNotNull(flash)
        assertEquals(StreamMediaType.PROGRESSIVE, flash!!.mediaType)
        assertEquals("480p", flash.qualityBadge)

        // Broken WebP stream from Cyneva must be rejected, VPN84 must succeed with normalized Albanian ("sq") sub
        assertFalse(streams.any { it.serverName.contains("VidRock Astra") })
        val vpn84 = streams.firstOrNull { it.serverName == "Zenox VPN84 1080p" }
        assertNotNull(vpn84)
        assertEquals("sq", vpn84!!.subtitles.first().language)
        assertEquals("Albanian", vpn84.subtitles.first().label)

        val pulse = streams.firstOrNull { it.serverName == "Zenox Pulse" }
        assertNotNull(pulse)
        assertEquals(listOf("fr", "en"), pulse!!.audioLanguages)
        assertTrue(pulse.isMultiAudio)
    }

    @Test
    fun zenoxTvSeriesUsesSeriesAndEpisodeEndpoints() = runBlocking {
        val mpegTsBytes = ByteArray(188).also {
            it[0] = 0x47
            it[3] = 0x10
        }
        val requestedUrls = ArrayList<String>()

        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                requestedUrls.add(url)
                when (url) {
                    "https://mx.mock/api/purstream/tv/1396/stream?season=2&episode=3" -> {
                        val json = """{"sources":[{"url":"https://fp.mock/tv/master.m3u8","name":"pulse | 1080p | MULTI"}]}"""
                        buildResponse(req, 200, json.toByteArray(), "application/json")
                    }
                    "https://fp.mock/tv/master.m3u8" -> {
                        val m3u = """
                            #EXTM3U
                            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="English",LANGUAGE="en",URI="a_en.m3u8"
                            #EXT-X-STREAM-INF:BANDWIDTH=3000000,RESOLUTION=1280x720,AUDIO="audio"
                            720p/pl.m3u8
                        """.trimIndent()
                        buildResponse(req, 200, m3u.toByteArray(), "application/vnd.apple.mpegurl")
                    }
                    "https://fp.mock/tv/720p/pl.m3u8" -> buildResponse(req, 200, "#EXTM3U\n#EXTINF:5.0,\nseg0.ts".toByteArray(), "application/vnd.apple.mpegurl")
                    "https://fp.mock/tv/720p/seg0.ts" -> buildResponse(req, 206, mpegTsBytes, "video/mp2t")
                    else -> buildResponse(req, 404, ByteArray(0), "text/plain")
                }
            }
            .build()

        ZenoxProvider.httpClientOverrideForTest = mockClient
        ZenoxProvider.streamStartBaseUrlOverrideForTest = "https://ss.mock"
        ZenoxProvider.anigatoBaseUrlOverrideForTest = "https://ani.mock"
        ZenoxProvider.cynevaBaseUrlOverrideForTest = "https://cy.mock"
        ZenoxProvider.movixBaseUrlOverrideForTest = "https://mx.mock"
        ZenoxProvider.playApiBaseUrlOverrideForTest = "https://pa.mock"
        ZenoxProvider.movenerdsBaseUrlOverrideForTest = "https://mn.mock"

        val streams = ZenoxProvider.extractStreams(
            tmdbId = 1396,
            title = "Breaking Bad",
            isTv = true,
            season = 2,
            episode = 3
        )

        assertEquals(1, streams.size)
        assertTrue(requestedUrls.contains("https://ss.mock/Arke/tv/1396/2/3"))
        assertTrue(requestedUrls.contains("https://ani.mock/api/cinema/stream/tmdb-1396?type=series&season=2&episode=3"))
        assertTrue(requestedUrls.contains("https://cy.mock/api/v1/streams/tv/1396?season=2&episode=3"))
        assertTrue(requestedUrls.contains("https://mx.mock/api/purstream/tv/1396/stream?season=2&episode=3"))
        assertTrue(requestedUrls.contains("https://pa.mock/api/streams/castletv/tv/1396?season=2&episode=3"))
        assertTrue(requestedUrls.any { it.startsWith("https://mn.mock/api/stream?tmdbId=1396&type=tv") })
    }

    @Test
    fun zenoxPlayApiAndMovenerdsResolveRegionalHindiTvSeriesCleanly() = runBlocking {
        val mpegTsBytes = ByteArray(188).also {
            it[0] = 0x47
            it[3] = 0x10
        }

        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                when {
                    // Simulate Mirzapur S3E1: StreamStart / Movix / Anigato unavailable or returning empty
                    url == "https://pa.mock/api/streams/castletv/tv/84105?season=3&episode=1" -> {
                        val json = """
                            {
                              "streams": [
                                {
                                  "name": "CastleTV [Hindi] | 1080p",
                                  "url": "https://cdn.pa.mock/hls_mps/mirza/720/index.m3u8",
                                  "quality": "1080p",
                                  "headers": {"User-Agent": "CustomAgent"},
                                  "subtitles": [{"url": "https://subs.pa.mock/English.vtt", "lang": "en"}]
                                },
                                {
                                  "name": "CastleTV [Tamil] | 1080p",
                                  "url": "https://cdn.pa.mock/hls_mps/mirza/480/index.m3u8",
                                  "quality": "1080p",
                                  "subtitles": [{"url": "https://subs.pa.mock/English.vtt", "lang": "en"}]
                                }
                              ]
                            }
                        """.trimIndent()
                        buildResponse(req, 200, json.toByteArray(), "application/json")
                    }
                    url.startsWith("https://mn.mock/api/stream?tmdbId=84105&type=tv&title=Mirzapur&language=hi") -> {
                        val json = """
                            {
                              "language": "hi",
                              "primarySources": [
                                {"id": "vidzee-v6-hindi", "name": "VidZee • Studio CDN (720p HD)", "url": "/api/proxy/master.m3u8?src=vidzee", "type": "hls", "quality": "720p HD", "providerName": "VidZee", "language": "hi"}
                              ],
                              "subtitles": [
                                {"url": "https://subs.mn.mock/albanian.vtt", "language": "und", "label": "UND", "format": "vtt"}
                              ]
                            }
                        """.trimIndent()
                        buildResponse(req, 200, json.toByteArray(), "application/json")
                    }
                    url == "https://cdn.pa.mock/hls_mps/mirza/720/index.m3u8" ||
                        url == "https://cdn.pa.mock/hls_mps/mirza/480/index.m3u8" ||
                        url == "https://mn.mock/api/proxy/master.m3u8?src=vidzee" -> {
                        buildResponse(req, 200, "#EXTM3U\n#EXTINF:5.0,\nhttps://seg.mock/0.ts".toByteArray(), "application/vnd.apple.mpegurl")
                    }
                    url == "https://seg.mock/0.ts" -> buildResponse(req, 206, mpegTsBytes, "video/mp2t")
                    else -> buildResponse(req, 404, ByteArray(0), "text/plain")
                }
            }
            .build()

        ZenoxProvider.httpClientOverrideForTest = mockClient
        ZenoxProvider.streamStartBaseUrlOverrideForTest = "https://ss.mock"
        ZenoxProvider.anigatoBaseUrlOverrideForTest = "https://ani.mock"
        ZenoxProvider.cynevaBaseUrlOverrideForTest = "https://cy.mock"
        ZenoxProvider.movixBaseUrlOverrideForTest = "https://mx.mock"
        ZenoxProvider.playApiBaseUrlOverrideForTest = "https://pa.mock"
        ZenoxProvider.movenerdsBaseUrlOverrideForTest = "https://mn.mock"

        val streams = ZenoxProvider.extractStreams(
            tmdbId = 84105,
            title = "Mirzapur",
            isTv = true,
            season = 3,
            episode = 1,
            year = "2018"
        )

        assertEquals(3, streams.size)
        val hindiCastle = streams.firstOrNull { it.serverName == "Zenox Castle (Hindi)" }
        assertNotNull(hindiCastle)
        assertEquals("720p", hindiCastle!!.qualityBadge)
        assertEquals(listOf("hi"), hindiCastle.audioLanguages)
        assertEquals("https://subs.pa.mock/English.vtt", hindiCastle.subtitles.first().url)

        val tamilCastle = streams.firstOrNull { it.serverName == "Zenox Castle (Tamil)" }
        assertNotNull(tamilCastle)
        assertEquals("480p", tamilCastle!!.qualityBadge)
        assertEquals(listOf("ta"), tamilCastle.audioLanguages)

        val vidzee = streams.firstOrNull { it.serverName == "Zenox VidZee (Hindi)" }
        assertNotNull(vidzee)
        assertEquals("sq", vidzee!!.subtitles.first().language)
        assertEquals("Albanian", vidzee.subtitles.first().label)
    }

    @Test
    fun registryHealthAndDisplayNamesIncludeZenox() = runBlocking {
        assertTrue(StreamPreferencePolicy.DEFAULT_PROVIDER_ORDER.contains("zenox"))
        assertEquals("Zenox", RemoteJsProviderRunner.displayNameForProvider("zenox"))

        val fakeStream = StreamItem(
            url = "https://example.com/zenox.m3u8",
            title = "Inception",
            providerId = "zenox",
            providerName = "Zenox",
            qualityBadge = "4K"
        )
        ZenoxProvider.extractionOverrideForTest = { _, _, _, _, _ -> listOf(fakeStream) }

        val report = ProviderHealthInspector.inspectSingleProvider("zenox")
        assertNotNull(report)
        assertEquals(1, report.streamCount)
    }
}
