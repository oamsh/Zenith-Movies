package com.oam.zenithmovies.data.provider

import androidx.media3.common.MimeTypes
import com.google.gson.JsonParser
import com.oam.zenithmovies.data.repository.StreamPreferencePolicy
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class DuloAndZxcStreamProvidersTest {

    @Before
    fun setUp() {
        MultiProviderResolver.clearAllEmbedProbeStateForTest()
        DuloProvider.resetForTest()
        ZxcStreamProvider.resetForTest()
        ProviderHealthInspector.resetForTest()
    }

    @After
    fun tearDown() {
        MultiProviderResolver.clearAllEmbedProbeStateForTest()
        DuloProvider.resetForTest()
        ZxcStreamProvider.resetForTest()
        ProviderHealthInspector.resetForTest()
    }

    private fun buildResponse(
        req: okhttp3.Request,
        code: Int,
        body: ByteArray,
        contentType: String,
        extraHeaders: Map<String, String> = emptyMap()
    ): Response {
        val builder = Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "Error")
            .body(body.toResponseBody(contentType.toMediaType()))
        extraHeaders.forEach { (k, v) -> builder.header(k, v) }
        return builder.build()
    }

    @Test
    fun duloPollsPendingTokenFiltersDeadCdnAndMergesSubtitles() = runBlocking {
        val resolveCalls = AtomicInteger(0)
        var secondResolveSawToken = false

        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                when {
                    url.startsWith("https://dulo.mock/api/streams/resolve") -> {
                        val callNum = resolveCalls.incrementAndGet()
                        if (callNum == 1) {
                            val json = """
                                {
                                  "found": true,
                                  "pending": true,
                                  "sources": [
                                    { "label": "Lotus Antler · 1080p", "url": "https://cdn.dulo.mock/lotus/index.m3u8" }
                                  ]
                                }
                            """.trimIndent()
                            buildResponse(req, 200, json.toByteArray(), "application/json", mapOf("X-Token" to "tok-123"))
                        } else {
                            secondResolveSawToken = req.header("X-Token") == "tok-123"
                            val json = """
                                {
                                  "found": true,
                                  "pending": false,
                                  "sources": [
                                    {
                                      "label": "Lotus Antler · 1080p",
                                      "url": "https://cdn.dulo.mock/lotus/index.m3u8"
                                    },
                                    {
                                      "label": "Lilac Jade · 1080p",
                                      "url": "https://cdn.dulo.mock/lilac/index.m3u8",
                                      "captions": [
                                        { "id": "en", "url": "https://sub.dulo.mock/en.vtt", "language": "en", "display": "English", "format": "vtt" }
                                      ]
                                    },
                                    {
                                      "label": "Ivy Antler · 720p",
                                      "url": "https://cdn.dulo.mock/ivy/index.m3u8"
                                    }
                                  ]
                                }
                            """.trimIndent()
                            buildResponse(req, 200, json.toByteArray(), "application/json")
                        }
                    }
                    url.startsWith("https://dulo.mock/api/subtitles/search") -> {
                        val subsJson = """
                            [
                              { "url": "https://cache.vdrk.site/hi.vtt", "language": "hi", "display": "Hindi", "format": "vtt" },
                              { "url": "https://cache.vdrk.site/en.srt", "language": "en", "display": "English (CC)", "format": "srt" }
                            ]
                        """.trimIndent()
                        buildResponse(req, 200, subsJson.toByteArray(), "application/json")
                    }
                    url == "https://cdn.dulo.mock/lotus/index.m3u8" ||
                        url == "https://cdn.dulo.mock/lilac/index.m3u8" ||
                        url == "https://cdn.dulo.mock/ivy/index.m3u8" -> {
                        val pathSeg = url.substringBeforeLast('/') + "/seg0.ts"
                        val m3u = "#EXTM3U\n#EXT-X-TARGETDURATION:10\n#EXTINF:10.0,\n$pathSeg\n#EXT-X-ENDLIST"
                        buildResponse(req, 200, m3u.toByteArray(), "application/vnd.apple.mpegurl")
                    }
                    url == "https://cdn.dulo.mock/lotus/seg0.ts" -> {
                        buildResponse(req, 403, """{"error":"forbidden"}""".toByteArray(), "application/json")
                    }
                    url == "https://cdn.dulo.mock/lilac/seg0.ts" || url == "https://cdn.dulo.mock/ivy/seg0.ts" -> {
                        val fakeTs = byteArrayOf(0x47, 0x40, 0x11, 0x10)
                        buildResponse(req, 206, fakeTs, "image/jpeg")
                    }
                    else -> buildResponse(req, 404, ByteArray(0), "text/plain")
                }
            }
            .build()

        DuloProvider.httpClientOverrideForTest = mockClient
        DuloProvider.baseUrlOverrideForTest = "https://dulo.mock"

        val streams = DuloProvider.extractStreams(
            tmdbId = 27205,
            title = "Inception",
            year = "2010",
            imdbId = "tt1375666",
            isTv = false
        )

        assertTrue(secondResolveSawToken)
        assertEquals(2, streams.size)
        assertEquals(listOf("1080p", "720p"), streams.map { it.qualityBadge })
        assertTrue(streams.none { it.serverName.contains("Lotus") })
        assertTrue(streams.all { it.stripDefaultReferer && it.headers["Origin"] == "https://dulo.mock" })
        val subs = streams.first().subtitles
        assertEquals(3, subs.size)
        assertTrue(subs.any { it.language == "hi" && it.mimeType == MimeTypes.TEXT_VTT })
        assertTrue(subs.any { it.url.endsWith("en.srt") && it.mimeType == MimeTypes.APPLICATION_SUBRIP })
    }

    @Test
    fun zxcStreamDecryptsOpenSslAndV3LinksQueriesHindiDubsAndOmitsRefererOnHakunaymatata() = runBlocking {
        val passphrase = "7f4c9e2a81d63b05c4f7a9e8126d3b50e1a8c7f23d9465ab0c6e9f1d4a7b832c"
        val vidKey = "33f073c55f6d79123165c2153a4cd578"
        var gayIdWasString = false
        var hakunaymatataSawReferer = false

        fun encryptV3(plaintext: String): String {
            val iv = ByteArray(16).also { SecureRandom().nextBytes(it) }
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(vidKey.toByteArray(Charsets.UTF_8), "AES"), IvParameterSpec(iv))
            val ct = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
            val raw = ByteArray(iv.size + ct.size)
            System.arraycopy(iv, 0, raw, 0, iv.size)
            System.arraycopy(ct, 0, raw, iv.size, ct.size)
            return "v3_" + Base64.getEncoder().encodeToString(raw)
        }

        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                when {
                    url == "https://zxc.mock/backend_/gay" -> {
                        val buf = Buffer()
                        req.body!!.writeTo(buf)
                        val bodyJson = JsonParser.parseString(buf.readUtf8()).asJsonObject
                        val idEl = bodyJson.get("a8f31c9e72d64b05f341a3ecb310")
                        gayIdWasString = idEl != null && idEl.isJsonPrimitive && idEl.asJsonPrimitive.isString
                        val json = """{"token":"tok-zxc","ts":1798200000000}"""
                        buildResponse(req, 200, json.toByteArray(), "application/json")
                    }
                    url.startsWith("https://zxc.mock/backend_/sources/orion?") -> {
                        val isHindi = url.contains("dubCode=hi")
                        val enc4k = ZxcStreamProvider.cryptoJsEncrypt("https://bcdnt.hakunaymatata.com/4k/movie.mp4", passphrase)
                        val enc1080 = ZxcStreamProvider.cryptoJsEncrypt("https://bcdnt.hakunaymatata.com/1080/movie.mp4", passphrase)
                        val encHi480 = ZxcStreamProvider.cryptoJsEncrypt("https://bcdnt.hakunaymatata.com/hi/movie480.mp4", passphrase)
                        val linksJson = if (isHindi) {
                            """[{"type":"mp4","link":"$encHi480","resolution":480}]"""
                        } else {
                            """[{"type":"mp4","link":"$enc4k","resolution":2160},{"type":"mp4","link":"$enc1080","resolution":1080}]"""
                        }
                        val json = """
                            {
                              "success": true,
                              "links": $linksJson,
                              "dubs": [
                                { "type": 0, "lanCode": "en", "lanName": "Original Audio", "original": true },
                                { "type": 0, "lanCode": "hi", "lanName": "Hindi dub", "original": false }
                              ]
                            }
                        """.trimIndent()
                        buildResponse(req, 200, json.toByteArray(), "application/json")
                    }
                    url.startsWith("https://zxc.mock/backend_/sources/ursa?") -> {
                        val encHls = ZxcStreamProvider.cryptoJsEncrypt("https://vidstuck.mock/backend/servers/ursa/edge?url=abc", passphrase)
                        val json = """{"success":true,"links":[{"type":"hls","link":"$encHls","resolution":null}]}"""
                        buildResponse(req, 200, json.toByteArray(), "application/json")
                    }
                    url.startsWith("https://zxc.mock/backend_/sources/") -> {
                        buildResponse(req, 404, """{"success":false}""".toByteArray(), "application/json")
                    }
                    url == "https://vidstuck.mock/backend/happynewyear" -> {
                        val json = """{"token":"tok-vid","ts":1798200000001,"sessionId":"sess-1"}"""
                        buildResponse(req, 200, json.toByteArray(), "application/json")
                    }
                    url == "https://vidstuck.mock/backend/servers/ursa/edge?url=abc" -> {
                        val m3u = """
                            #EXTM3U
                            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="g1",NAME="Original Audio",DEFAULT=YES,URI="https://vidstuck.mock/backend/servers/ursa/edge?url=aud"
                            #EXT-X-STREAM-INF:BANDWIDTH=2800000,RESOLUTION=1920x800,AUDIO="g1"
                            https://vidstuck.mock/backend/servers/ursa/edge?url=vid
                        """.trimIndent()
                        buildResponse(req, 200, m3u.toByteArray(), "application/vnd.apple.mpegurl")
                    }
                    url == "https://vidstuck.mock/backend/servers/ursa/edge?url=vid" -> {
                        val m3u = "#EXTM3U\n#EXTINF:5.0,\nhttps://vidstuck.mock/seg0.ts"
                        buildResponse(req, 200, m3u.toByteArray(), "application/vnd.apple.mpegurl")
                    }
                    url.startsWith("https://vidstuck.mock/backend/servers/daedalus?") -> {
                        val encDash = encryptV3("https://cdn.vidstuck.mock/dash/manifest.mpd")
                        val json = """{"success":true,"links":[{"type":"dash","link":"$encDash","resolution":1080}]}"""
                        buildResponse(req, 200, json.toByteArray(), "application/json")
                    }
                    url.startsWith("https://vidstuck.mock/backend/servers/") -> {
                        buildResponse(req, 404, """{"success":false}""".toByteArray(), "application/json")
                    }
                    url.startsWith("https://vidstuck.mock/backend/subtitle?") -> {
                        val json = """{"captions":[{"url":"https://subs.vidstuck.mock/en.vtt","display":"English"}]}"""
                        buildResponse(req, 200, json.toByteArray(), "application/json")
                    }
                    url.startsWith("https://bcdnt.hakunaymatata.com/") -> {
                        if (req.header("Referer") != null || req.header("Origin") != null) {
                            hakunaymatataSawReferer = true
                            buildResponse(req, 429, "Rate Limited".toByteArray(), "text/html")
                        } else {
                            buildResponse(req, 206, byteArrayOf(0x00, 0x00, 0x00, 0x20), "video/mp4")
                        }
                    }
                    url == "https://vidstuck.mock/seg0.ts" -> {
                        buildResponse(req, 206, byteArrayOf(0x47, 0x40, 0x11, 0x10), "video/mp2t")
                    }
                    url == "https://cdn.vidstuck.mock/dash/manifest.mpd" -> {
                        buildResponse(req, 206, "<MPD/>".toByteArray(), "application/dash+xml")
                    }
                    else -> buildResponse(req, 404, ByteArray(0), "text/plain")
                }
            }
            .build()

        ZxcStreamProvider.httpClientOverrideForTest = mockClient
        ZxcStreamProvider.zxcBaseUrlOverrideForTest = "https://zxc.mock"
        ZxcStreamProvider.vidstuckBaseUrlOverrideForTest = "https://vidstuck.mock"

        val streams = ZxcStreamProvider.extractStreams(
            tmdbId = 27205,
            title = "Inception",
            year = "2010",
            imdbId = "tt1375666",
            isTv = false
        )

        assertTrue(gayIdWasString)
        assertFalse("hakunaymatata URLs must strip Referer/Origin", hakunaymatataSawReferer)
        assertEquals(
            "Got streams: ${streams.map { "${it.serverName}:${it.qualityBadge}:${it.mediaType}:${it.url}" }}",
            5,
            streams.size
        )
        // Hindi dub is prioritized first, followed by 4K / 1080p MP4, HLS master, and DASH
        assertEquals("hi", streams.first().audioLanguages.first())
        assertEquals("480p", streams.first().qualityBadge)
        assertTrue(streams.any { it.qualityBadge == "4K" && it.mediaType == StreamMediaType.PROGRESSIVE })
        assertTrue(streams.any { it.qualityBadge == "1080p" && it.mediaType == StreamMediaType.HLS })
        assertTrue(streams.any { it.mediaType == StreamMediaType.DASH && it.mimeType == MimeTypes.APPLICATION_MPD })
        assertEquals(1, streams.first().subtitles.size)
    }

    @Test
    fun registryHealthAndDisplayNamesIncludeBothProviders() = runBlocking {
        assertTrue(StreamPreferencePolicy.DEFAULT_PROVIDER_ORDER.containsAll(listOf("dulo", "zxcstream")))
        assertEquals("Dulo", RemoteJsProviderRunner.displayNameForProvider("dulo"))
        assertEquals("ZxcStream", RemoteJsProviderRunner.displayNameForProvider("zxcstream"))

        val fakeStream = StreamItem(
            url = "https://example.com/ok.m3u8",
            title = "Inception",
            providerId = "dulo",
            providerName = "Dulo",
            qualityBadge = "1080p"
        )
        DuloProvider.extractionOverrideForTest = { _, _, _, _, _ -> listOf(fakeStream) }
        ZxcStreamProvider.extractionOverrideForTest = { _, _, _, _, _ -> listOf(fakeStream.copy(providerId = "zxcstream")) }

        for (id in listOf("dulo", "zxcstream")) {
            val report = ProviderHealthInspector.inspectSingleProvider(id)
            assertNotNull(report)
            assertTrue(report.streamCount == 1)
        }
    }
}
