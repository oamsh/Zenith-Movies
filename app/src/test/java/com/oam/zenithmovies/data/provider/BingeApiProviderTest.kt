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
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BingeApiProviderTest {

    @Before
    fun setUp() {
        BingeApiProvider.resetForTest()
    }

    @After
    fun tearDown() {
        BingeApiProvider.resetForTest()
    }

    @Test
    fun buildEmbedUrl_formatsMovieAndTvRoutesExactly() {
        assertEquals(
            "https://bingeapi.st/embed/movie/299534",
            BingeApiProvider.buildEmbedUrl("https://bingeapi.st/", 299534, isTv = false, season = 1, episode = 1)
        )
        assertEquals(
            "https://bingeapi.st/embed/tv/1396/1/1",
            BingeApiProvider.buildEmbedUrl("https://bingeapi.st/", 1396, isTv = true, season = 1, episode = 1)
        )
    }

    @Test
    fun xorCodecAndRewriteHelpers_matchBBHlsObfLoaderBehavior() {
        BingeApiProvider.registerObfHosts(listOf("custom.obf-cdn.example"))

        assertEquals(
            "https://57a7d702.f6ewg6q3.workers.dev/abc/master.txt?r=123",
            BingeApiProvider.rewriteObfPlaylistUrl("https://57a7d702.f6ewg6q3.workers.dev/abc/master.m3u8?r=123")
        )
        assertEquals(
            "https://custom.obf-cdn.example/v1/playlist.txt",
            BingeApiProvider.rewriteObfPlaylistUrl("https://custom.obf-cdn.example/v1/playlist.m3u8")
        )
        assertEquals(
            "https://regular-cdn.example/hls/master.m3u8",
            BingeApiProvider.rewriteObfPlaylistUrl("https://regular-cdn.example/hls/master.m3u8")
        )

        val plainPlaylist = "#EXTM3U\n#EXT-X-VERSION:3\n".toByteArray(Charsets.UTF_8)
        val encoded = xorEncode(plainPlaylist)
        assertTrue(BingeApiProvider.isXorObfuscatedPlaylist(encoded))
        assertArrayEquals(plainPlaylist, BingeApiProvider.decodePlaylistBytesIfObfuscated(encoded))
        assertFalse(BingeApiProvider.isXorObfuscatedPlaylist(plainPlaylist))
        assertArrayEquals(plainPlaylist, BingeApiProvider.decodePlaylistBytesIfObfuscated(plainPlaylist))

        // Binary MPEG-TS data must never be treated as an XOR playlist
        val tsBytes = ByteArray(188) { idx -> if (idx == 0) 0x47.toByte() else 0x1A }
        assertFalse(BingeApiProvider.isXorObfuscatedPlaylist(tsBytes))
        assertArrayEquals(tsBytes, BingeApiProvider.decodePlaylistBytesIfObfuscated(tsBytes))
    }

    @Test
    fun parseResolveResponseJson_extractsCodecsAudiosProgressiveQualitiesAndSubtitles() {
        val resolveJson = """
            {
              "url": "https://57a7d702.f6ewg6q3.workers.dev/path/master.m3u8?r=1",
              "type": "hls",
              "codecs": [
                {
                  "codec": "h265",
                  "url": "https://57a7d702.f6ewg6q3.workers.dev/hevc/master.m3u8?r=2",
                  "type": "hls",
                  "audios": [
                    {"label": "English", "url": "https://57a7d702.f6ewg6q3.workers.dev/hevc-en/master.m3u8"},
                    {"label": "Hindi", "url": "https://57a7d702.f6ewg6q3.workers.dev/hevc-hi/master.m3u8"}
                  ]
                },
                {
                  "codec": "h264",
                  "type": "progressive",
                  "qualities": [
                    {"label": "1080p", "url": "https://cdn.example/video-1080p.mp4"},
                    {"label": "720p", "url": "https://cdn.example/video-720p.mp4"}
                  ]
                }
              ],
              "subtitles": [
                {"url": "https://scrapemaster.net/subtitles/en.vtt", "lang": "eng", "label": "English"},
                {"url": "https://scrapemaster.net/subtitles/hi.vtt", "lang": "hin", "label": "Hindi"},
                {"url": "https://scrapemaster.net/subtitles/pob.vtt", "lang": "pob", "label": "Portuguese (BR)"}
              ]
            }
        """.trimIndent()

        val parsed = BingeApiProvider.parseResolveResponseJson(
            serverId = "95",
            serverLabel = "Regulus",
            payloadJson = resolveJson,
            baseUrl = "https://bingeapi.st"
        )
        assertNotNull(parsed)
        assertEquals("Regulus", parsed!!.serverLabel)
        assertEquals(4, parsed.variants.size)
        assertEquals("https://57a7d702.f6ewg6q3.workers.dev/hevc-en/master.txt", parsed.variants[0].url)
        assertEquals("English", parsed.variants[0].audioLabel)
        assertEquals("h265", parsed.variants[0].codecHint)
        assertEquals("Hindi", parsed.variants[1].audioLabel)
        assertEquals(StreamMediaType.PROGRESSIVE, parsed.variants[2].mediaType)
        assertEquals(1080, parsed.variants[2].declaredHeight)
        assertEquals(3, parsed.subtitles.size)
        assertEquals("en", parsed.subtitles[0].language)
        assertEquals("hi", parsed.subtitles[1].language)
        assertEquals("pt", parsed.subtitles[2].language)
    }

    @Test
    fun extractStreams_decodesXorTxtPlaylistsHandlesHtmlSegmentsAndMergesAudioAndSubtitles() = runBlocking {
        val masterM3u = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="HINDI 2.0",LANGUAGE="hi",DEFAULT=YES,URI="https://57a7d702.f6ewg6q3.workers.dev/cnkb2/audio-hi.m3u8?r=1"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="ENGLISH 5.1",LANGUAGE="en",DEFAULT=NO,URI="https://57a7d702.f6ewg6q3.workers.dev/cnkb2/audio-en.m3u8?r=1"
            #EXT-X-STREAM-INF:BANDWIDTH=12000000,RESOLUTION=3840x2160,AUDIO="aud"
            https://57a7d702.f6ewg6q3.workers.dev/cnkb2/2160p.m3u8?r=1
            #EXT-X-STREAM-INF:BANDWIDTH=4000000,RESOLUTION=1920x1080,AUDIO="aud"
            https://57a7d702.f6ewg6q3.workers.dev/cnkb2/1080p.m3u8?r=1
        """.trimIndent()

        val variant2160pM3u = """
            #EXTM3U
            #EXT-X-TARGETDURATION:4
            #EXTINF:4.0,
            https://barracudaaquarium.cfd/seg/0.html?t=xyz
        """.trimIndent()

        val fakeTsSegment = ByteArray(188) { i -> if (i == 0) 0x47.toByte() else 0x11 }

        val client = OkHttpClient.Builder()
            .addInterceptor(BingeApiProvider.createMediaInterceptor())
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                when (req.url.toString()) {
                    "https://57a7d702.f6ewg6q3.workers.dev/cnkb2/master.txt?r=1" -> bytesResponse(
                        req, 200, "text/plain", xorEncode(masterM3u.toByteArray(Charsets.UTF_8))
                    )
                    "https://57a7d702.f6ewg6q3.workers.dev/cnkb2/2160p.txt?r=1" -> bytesResponse(
                        req, 200, "text/plain", xorEncode(variant2160pM3u.toByteArray(Charsets.UTF_8))
                    )
                    "https://barracudaaquarium.cfd/seg/0.html?t=xyz" -> bytesResponse(
                        req, 206, "text/html", fakeTsSegment
                    )
                    else -> textResponse(req, 404, "text/plain", "Not Found")
                }
            })
            .build()

        BingeApiProvider.baseUrlOverrideForTest = "https://bingeapi.st"
        BingeApiProvider.httpClientOverrideForTest = client
        BingeApiProvider.sessionCollectorOverrideForTest = { embedUrl, isTv, _, _ ->
            assertEquals("https://bingeapi.st/embed/movie/1417487", embedUrl)
            assertFalse(isTv)
            val payload = BingeApiProvider.parseResolveResponseJson(
                serverId = "80",
                serverLabel = "Sirius",
                payloadJson = """
                    {
                      "url": "https://57a7d702.f6ewg6q3.workers.dev/cnkb2/master.m3u8?r=1",
                      "type": "hls",
                      "subtitles": [
                        {"url": "https://scrapemaster.net/subtitles/hi.vtt", "lang": "hin", "label": "Hindi"},
                        {"url": "https://scrapemaster.net/subtitles/en.vtt", "lang": "eng", "label": "English"}
                      ]
                    }
                """.trimIndent(),
                baseUrl = "https://bingeapi.st"
            )!!
            BingeApiProvider.CollectedBingeApiSession(
                payloads = listOf(payload),
                obfHosts = listOf("57a7d702.f6ewg6q3.workers.dev", "barracudaaquarium.cfd"),
                cookie = null
            )
        }

        val streams = BingeApiProvider.extractStreams(
            tmdbId = 1417487,
            title = "Chor Nikal Ke Bhaga 2",
            isTv = false,
            season = 1,
            episode = 1
        )
        assertEquals(1, streams.size)
        val sirius = streams.first()
        assertEquals("https://57a7d702.f6ewg6q3.workers.dev/cnkb2/master.txt?r=1", sirius.url)
        assertEquals("4K", sirius.qualityBadge)
        assertTrue(sirius.serverName.contains("Sirius"))
        assertTrue(sirius.serverName.contains("4K/1080p"))
        assertTrue(sirius.isMultiAudio)
        assertTrue(sirius.audioLanguages.containsAll(listOf("hi", "en")))
        assertEquals("https://bingeapi.st", sirius.headers["Origin"])
        assertEquals("https://bingeapi.st/", sirius.headers["Referer"])
        assertEquals(2, sirius.subtitles.size)
        assertTrue(sirius.subtitles.any { it.language == "hi" })
        assertTrue(sirius.subtitles.any { it.language == "en" })
    }

    @Test
    fun registeredInPolicyAndHealthInspector() = runBlocking {
        assertTrue(StreamPreferencePolicy.DEFAULT_PROVIDER_ORDER.contains(BingeApiProvider.PROVIDER_ID))
        assertEquals("BingeAPI", RemoteJsProviderRunner.displayNameForProvider("bingeapi"))

        BingeApiProvider.extractionOverrideForTest = { _, _, _, _, _ ->
            listOf(
                StreamItem(
                    url = "https://57a7d702.f6ewg6q3.workers.dev/tv/1396/1/1/master.txt",
                    mediaType = StreamMediaType.HLS,
                    providerId = "bingeapi",
                    providerName = "BingeAPI",
                    serverName = "BingeAPI Sirius · 1080p/720p",
                    qualityBadge = "1080p"
                )
            )
        }

        val report = ProviderHealthInspector.evaluateExtractedStreams(
            providerId = "bingeapi",
            streams = BingeApiProvider.extractStreams(1396, "Breaking Bad", true, 1, 1),
            timedOut = false,
            errorMessage = null,
            cdnProbe = { stream ->
                StreamFastArbiter.ProbeResult(stream = stream, isHealthy = true, latencyMs = 28L)
            }
        )
        assertEquals(ProviderHealthStatus.HEALTHY, report.status)
        assertEquals("bingeapi", report.providerId)
        assertEquals(1, report.streamCount)
    }

    @Test
    fun streamingXorInterceptor_decodesOverTwoMegabytePlaylistAndPriorityPrefersGlobalForEnglish() {
        val enOrder = BingeApiProvider.priorityKeywordsForLanguage("en")
        val hiOrder = BingeApiProvider.priorityKeywordsForLanguage("hi")
        assertTrue(enOrder.indexOf("yildun") < enOrder.indexOf("aldebaran"))
        assertTrue(hiOrder.indexOf("aldebaran") < hiOrder.indexOf("yildun"))

        // Build a > 2.5 MB playlist to verify zero-buffer streaming across 32-byte XOR boundaries
        val sb = StringBuilder("#EXTM3U\n#EXT-X-VERSION:7\n#EXT-X-TARGETDURATION:4\n")
        val fillerUrl = "https://bakeryordersonline.cyou/" + "a".repeat(900) + ".html?t=xyz\n"
        repeat(2800) {
            sb.append("#EXTINF:4.0,\n").append(fillerUrl)
        }
        val hugePlain = sb.toString().toByteArray(Charsets.UTF_8)
        assertTrue(hugePlain.size > 2_500_000)
        val hugeXor = xorEncode(hugePlain)

        var networkHits = 0
        val client = OkHttpClient.Builder()
            .addInterceptor(BingeApiProvider.createMediaInterceptor())
            .addInterceptor(Interceptor { chain ->
                networkHits++
                val req = chain.request()
                assertEquals("identity", req.header("Accept-Encoding"))
                assertEquals("https://57a7d702.f6ewg6q3.workers.dev/big/2160p.txt?r=9", req.url.toString())
                bytesResponse(req, 200, "text/plain", hugeXor)
            })
            .build()

        val resp = client.newCall(
            okhttp3.Request.Builder()
                .url("https://57a7d702.f6ewg6q3.workers.dev/big/2160p.m3u8?r=9")
                .build()
        ).execute()
        assertEquals(200, resp.code)
        assertTrue(resp.header("Content-Type").orEmpty().contains("mpegurl"))
        val decoded = resp.body!!.bytes()
        assertArrayEquals(hugePlain, decoded)
        assertEquals(1, networkHits)

        // Second request hits decoded in-memory playlist cache without re-fetching from network
        val cachedResp = client.newCall(
            okhttp3.Request.Builder()
                .url("https://57a7d702.f6ewg6q3.workers.dev/big/2160p.txt?r=9")
                .build()
        ).execute()
        assertEquals(200, cachedResp.code)
        assertArrayEquals(hugePlain, cachedResp.body!!.bytes())
        assertEquals(1, networkHits)

        // Non-essential WebView asset filtering spares API / bundle / Turnstile calls
        assertTrue(BingeApiProvider.isNonEssentialWebAssetUrl("https://bingeapi.st/assets/app.css?v=1"))
        assertTrue(BingeApiProvider.isNonEssentialWebAssetUrl("https://scrapemaster.net/subtitles/en.vtt"))
        assertFalse(BingeApiProvider.isNonEssentialWebAssetUrl("https://bingeapi.st/assets/js/player/player.bundle.min.js"))
        assertFalse(BingeApiProvider.isNonEssentialWebAssetUrl("https://bingeapi.st/api/player/sources?tmdb=27205"))
    }

    private fun xorEncode(bytes: ByteArray): ByteArray {
        val out = ByteArray(bytes.size)
        val key = BingeApiProvider.OBF_XOR_KEY
        for (i in bytes.indices) {
            out[i] = (bytes[i].toInt() xor (key[i % key.size].toInt() and 0xFF)).toByte()
        }
        return out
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

    @Test
    fun streamResultCache_avoidsRedundantWebViewQuotaHitsOnRepeatExtracts() = runBlocking {
        var collectorCalls = 0
        BingeApiProvider.httpClientOverrideForTest = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val u = req.url.toString()
                when {
                    u.contains("/master.m3u8") -> textResponse(
                        req,
                        200,
                        "application/vnd.apple.mpegurl",
                        """
                        #EXTM3U
                        #EXT-X-STREAM-INF:BANDWIDTH=3000000,RESOLUTION=1920x1080
                        https://cdn.example.com/1080.m3u8
                        """.trimIndent()
                    )
                    u.contains("/1080.m3u8") -> textResponse(
                        req,
                        200,
                        "application/vnd.apple.mpegurl",
                        "#EXTM3U\n#EXTINF:4.0,\nhttps://cdn.example.com/seg0.ts\n"
                    )
                    else -> textResponse(req, 404, "text/plain", "not found")
                }
            }
            .build()

        BingeApiProvider.sessionCollectorOverrideForTest = { _, _, _, _ ->
            collectorCalls++
            BingeApiProvider.CollectedBingeApiSession(
                payloads = listOf(
                    BingeApiProvider.ResolvedServerPayload(
                        serverId = "sirius",
                        serverLabel = "Sirius",
                        variants = listOf(
                            BingeApiProvider.StreamVariantSpec(
                                url = "https://cdn.example.com/master.m3u8",
                                mediaType = StreamMediaType.HLS
                            )
                        ),
                        subtitles = emptyList()
                    )
                )
            )
        }

        val first = BingeApiProvider.extractStreams(27205, "Inception", false, 1, 1, "en")
        val reEmitted = ArrayList<StreamItem>()
        val second = BingeApiProvider.extractStreams(
            tmdbId = 27205,
            title = "Inception",
            isTv = false,
            season = 1,
            episode = 1,
            originalLanguage = "en",
            singleServerOnly = true,
            onStreamFound = { reEmitted.add(it) }
        )

        assertEquals(1, collectorCalls)
        assertEquals(1, first.size)
        assertEquals(first, second)
        assertEquals(1, reEmitted.size)
    }

    @Test
    fun rateLimitCooldown_shortCircuitsExtractAndSurfacesHealthDetail() = runBlocking {
        BingeApiProvider.recordRateLimited(retryAfterSec = 2160L, reason = "sources_429")
        assertTrue(BingeApiProvider.getRemainingRateLimitCooldownSec() in 2100L..2160L)

        val streams = BingeApiProvider.extractStreams(27205, "Inception", false, 1, 1, "en")
        assertTrue(streams.isEmpty())

        val report = ProviderHealthInspector.inspectSingleProvider("bingeapi")
        assertEquals(ProviderHealthStatus.OFFLINE, report.status)
        assertTrue("Expected rate-limit detail, got: ${report.detail}", report.detail.contains("Play limit reached"))
        assertTrue("Expected retry minutes in detail, got: ${report.detail}", report.detail.contains("36m"))
        assertTrue("Should return fast without 12s timeout", report.latencyMs < 2_000L)
    }

    @Test
    fun buildEmbedHookJs_avoidsEagerBatchBlastsAndHandles429PlayLimit() {
        val enHook = BingeApiProvider.buildEmbedHookJs(originalLanguage = "en", singleServerOnly = false)
        val healthHook = BingeApiProvider.buildEmbedHookJs(originalLanguage = "hi", singleServerOnly = true)
        val hiHook = BingeApiProvider.buildEmbedHookJs(originalLanguage = "hi", singleServerOnly = false)

        assertFalse(enHook.contains("Promise.allSettled"))
        assertTrue(enHook.contains("var wantsIndianBackup = false;"))
        assertTrue(enHook.contains("var maxFailoverProbes = 3;"))
        assertTrue(enHook.contains("sources_429"))
        assertTrue(enHook.contains("resolve_429"))
        assertTrue(enHook.contains("dom_play_limit"))
        assertTrue(healthHook.contains("var singleServerOnly = true;"))
        assertTrue(healthHook.contains("var wantsIndianBackup = false;"))
        assertTrue(healthHook.contains("var maxFailoverProbes = 1;"))
        assertTrue(hiHook.contains("var wantsIndianBackup = true;"))
    }
}
