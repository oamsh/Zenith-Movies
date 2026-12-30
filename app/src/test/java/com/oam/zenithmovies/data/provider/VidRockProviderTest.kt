package com.oam.zenithmovies.data.provider

import com.oam.zenithmovies.data.repository.StreamPreferencePolicy
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class VidRockProviderTest {

    @Before
    fun setUp() {
        VidRockProvider.resetForTest()
    }

    @After
    fun tearDown() {
        VidRockProvider.resetForTest()
    }

    private fun encryptTestUrl(plainUrl: String, hexKey: String = VidRockProvider.DEFAULT_HEX_KEY): String {
        val keyBytes = ByteArray(32) { i -> hexKey.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
        val ct = cipher.doFinal(plainUrl.toByteArray(StandardCharsets.UTF_8))
        val combined = iv + ct
        return Base64.getUrlEncoder().withoutPadding().encodeToString(combined)
    }

    @Test
    fun urlBuildersAndAesGcmRoundTripWork() {
        assertEquals(
            "https://vidrock.net/api/movie/27205",
            VidRockProvider.buildApiUrl("https://vidrock.net/", 27205, isTv = false, season = 1, episode = 1)
        )
        assertEquals(
            "https://vidrock.net/api/tv/1396/2/4",
            VidRockProvider.buildApiUrl("https://vidrock.net/", 1396, isTv = true, season = 2, episode = 4)
        )
        assertEquals(
            listOf(
                "https://sub.vdrk.site/v1/movie/27205",
                "https://sub.vdrk.site/v2/movie/27205"
            ),
            VidRockProvider.buildVdrkSubUrls("https://sub.vdrk.site/", 27205, isTv = false, season = 1, episode = 1)
        )

        val secretUrl = "https://vedge.cursed.st/movie/27205/master.m3u8"
        val encrypted = encryptTestUrl(secretUrl)
        assertEquals(secretUrl, VidRockProvider.decryptUrlPayload(encrypted))
        assertNull(VidRockProvider.decryptUrlPayload("not-valid"))
    }

    @Test
    fun parseJsonQualityArrayAndVdrkSubtitlesWork() {
        val rawQualities = """
            [
              {"resolution": 360, "url": "https://cdn.vidrock.mock/360/index.m3u8"},
              {"resolution": 1080, "url": "https://cdn.vidrock.mock/1080/index.m3u8"},
              {"resolution": 720, "url": "https://cdn.vidrock.mock/720/index.m3u8"}
            ]
        """.trimIndent()
        val parsedQ = VidRockProvider.parseJsonQualityArray(rawQualities)
        assertEquals(listOf("1080p", "720p", "360p"), parsedQ.map { it.qualityLabel })

        val subsJson = """
            [
              {"label": "English", "file": "https://cache.vdrk.site/v1/vtt/movie/27205/English.vtt"},
              {"label": "Hindi2", "file": "https://cache.vdrk.site/v1/vtt/movie/27205/Hindi2.vtt"},
              {"label": "Portuguese (BR)5", "file": "https://cache.vdrk.site/v1/vtt/movie/27205/Portuguese (BR)5.vtt"}
            ]
        """.trimIndent()
        val subs = VidRockProvider.parseVdrkSubtitles(subsJson)
        assertEquals(3, subs.size)
        assertEquals(listOf("en", "hi", "pt"), subs.map { it.language })
        assertEquals("https://cache.vdrk.site/v1/vtt/movie/27205/Portuguese%20(BR)5.vtt", subs[2].url)
    }

    @Test
    fun extractStreams_expandsAdaptiveHlsMultiAudioFiltersDecoyWebpAndLoadsVdrkSubtitles() = runBlocking {
        val encAstra = encryptTestUrl("https://cdn.vidrock.mock/astra/master.m3u8")
        val encLyra = encryptTestUrl("https://cdn.vidrock.mock/lyra/playlist.m3u8")
        val encNova = encryptTestUrl("https://cdn.vidrock.mock/nova/master.m3u8")
        val encJsonSrv = encryptTestUrl("https://cdn.vidrock.mock/json/qualities.json")

        val fakeTs = byteArrayOf(0x47, 0x40, 0x00, 0x30) + ByteArray(60)
        val fakeWebp = "RIFF\u0040\u0000\u0000\u0000WEBPVP8X".toByteArray(StandardCharsets.US_ASCII) + ByteArray(56)

        val mockClient = OkHttpClient.Builder()
            .addInterceptor(VidRockProvider.createMediaInterceptor())
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                when {
                    url == "https://vidrock.mock/api/movie/27205" -> {
                        val json = """
                            {
                              "Nova": {"url": "$encNova", "language": "English", "type": "hls"},
                              "Astra": {"url": "$encAstra", "language": "English", "type": "hls"},
                              "Lyra": {"url": "$encLyra", "language": "Hindi", "type": "hls"},
                              "Orion": {"url": "$encJsonSrv", "language": "English", "type": "hls"},
                              "Atlas": {"url": "", "language": "", "type": ""}
                            }
                        """.trimIndent()
                        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                            .code(200).message("OK")
                            .body(json.toResponseBody("application/json".toMediaType()))
                            .build()
                    }
                    url == "https://sub.vidrock.mock/v1/movie/27205" -> {
                        val v1 = """
                            [
                              {"label": "English", "file": "https://cache.vidrock.mock/v1/en.vtt"},
                              {"label": "Hindi", "file": "https://cache.vidrock.mock/v1/hi.vtt"}
                            ]
                        """.trimIndent()
                        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                            .code(200).message("OK")
                            .body(v1.toResponseBody("application/json".toMediaType()))
                            .build()
                    }
                    url == "https://sub.vidrock.mock/v2/movie/27205" -> {
                        val v2 = """[{"label": "Arabic", "file": "https://cache.vidrock.mock/v2/ar.vtt"}]"""
                        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                            .code(200).message("OK")
                            .body(v2.toResponseBody("application/json".toMediaType()))
                            .build()
                    }
                    url == "https://cdn.vidrock.mock/astra/master.m3u8" -> {
                        val master = """
                            #EXTM3U
                            #EXT-X-STREAM-INF:BANDWIDTH=4400000,RESOLUTION=1920x800
                            https://cdn.vidrock.mock/astra/1080.m3u8
                            #EXT-X-STREAM-INF:BANDWIDTH=2300000,RESOLUTION=1280x534
                            https://cdn.vidrock.mock/astra/720.m3u8
                            #EXT-X-STREAM-INF:BANDWIDTH=730000,RESOLUTION=640x266
                            https://cdn.vidrock.mock/astra/360.m3u8
                        """.trimIndent()
                        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                            .code(200).message("OK")
                            .body(master.toResponseBody("application/vnd.apple.mpegurl".toMediaType()))
                            .build()
                    }
                    url.startsWith("https://cdn.vidrock.mock/astra/") && url.endsWith(".m3u8") -> {
                        val child = "#EXTM3U\n#EXTINF:6.0,\nhttps://cdn.vidrock.mock/astra/seg0.jpg"
                        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                            .code(200).message("OK")
                            .body(child.toResponseBody("application/vnd.apple.mpegurl".toMediaType()))
                            .build()
                    }
                    url == "https://cdn.vidrock.mock/astra/seg0.jpg" ||
                        url == "https://cdn.vidrock.mock/lyra/720/0.jpg" ||
                        url == "https://cdn.vidrock.mock/json/seg1080.ts" ||
                        url == "https://cdn.vidrock.mock/json/seg720.ts" -> {
                        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                            .code(206).message("Partial")
                            .body(fakeTs.toResponseBody("image/jpeg".toMediaType()))
                            .build()
                    }
                    url == "https://cdn.vidrock.mock/lyra/playlist.m3u8" -> {
                        val child = "#EXTM3U\n#EXTINF:6.0,\nhttps://cdn.vidrock.mock/lyra/720/0.jpg"
                        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                            .code(200).message("OK")
                            .body(child.toResponseBody("application/vnd.apple.mpegurl".toMediaType()))
                            .build()
                    }
                    url == "https://cdn.vidrock.mock/nova/master.m3u8" -> {
                        val child = "#EXTM3U\n#EXTINF:6.0,\nhttps://cdn.vidrock.mock/nova/fake.webp"
                        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                            .code(200).message("OK")
                            .body(child.toResponseBody("application/vnd.apple.mpegurl".toMediaType()))
                            .build()
                    }
                    url == "https://cdn.vidrock.mock/nova/fake.webp" -> {
                        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                            .code(206).message("Partial")
                            .body(fakeWebp.toResponseBody("image/webp".toMediaType()))
                            .build()
                    }
                    url == "https://cdn.vidrock.mock/json/qualities.json" -> {
                        val json = """
                            [
                              {"resolution": 1080, "url": "https://cdn.vidrock.mock/json/1080.m3u8"},
                              {"resolution": 720, "url": "https://cdn.vidrock.mock/json/720.m3u8"}
                            ]
                        """.trimIndent()
                        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                            .code(200).message("OK")
                            .body(json.toResponseBody("application/json".toMediaType()))
                            .build()
                    }
                    url == "https://cdn.vidrock.mock/json/1080.m3u8" -> {
                        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                            .code(200).message("OK")
                            .body("#EXTM3U\n#EXTINF:6.0,\nhttps://cdn.vidrock.mock/json/seg1080.ts".toResponseBody("application/vnd.apple.mpegurl".toMediaType()))
                            .build()
                    }
                    url == "https://cdn.vidrock.mock/json/720.m3u8" -> {
                        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                            .code(200).message("OK")
                            .body("#EXTM3U\n#EXTINF:6.0,\nhttps://cdn.vidrock.mock/json/seg720.ts".toResponseBody("application/vnd.apple.mpegurl".toMediaType()))
                            .build()
                    }
                    else -> {
                        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                            .code(404).message("Not Found")
                            .body("".toResponseBody("text/plain".toMediaType()))
                            .build()
                    }
                }
            }
            .build()

        VidRockProvider.httpClientOverrideForTest = mockClient
        VidRockProvider.baseUrlOverrideForTest = "https://vidrock.mock"
        VidRockProvider.subBaseUrlOverrideForTest = "https://sub.vidrock.mock"

        val streamed = ArrayList<StreamItem>()
        val result = VidRockProvider.extractStreams(
            tmdbId = 27205,
            title = "Inception",
            isTv = false,
            season = 1,
            episode = 1,
            onStreamFound = { streamed.add(it) }
        )

        // Nova (dummy WebP) must be rejected; Astra (1080p master), Lyra (Hindi 720p), Orion (1080p & 720p) succeed
        assertEquals(4, result.size)
        assertTrue(result.none { it.url.contains("nova") })
        assertTrue(streamed.isNotEmpty())

        val astra = result.firstOrNull { it.serverName.contains("Astra") }
        assertNotNull(astra)
        assertEquals("1080p", astra!!.qualityBadge)
        assertTrue(astra.serverName.contains("1080p/720p/360p"))
        assertEquals(3, astra.subtitles.size)
        assertTrue(astra.subtitles.any { it.language == "en" })
        assertTrue(astra.subtitles.any { it.language == "hi" })
        assertTrue(astra.subtitles.any { it.language == "ar" })

        val lyra = result.firstOrNull { it.serverName.contains("Lyra") }
        assertNotNull(lyra)
        assertEquals("720p", lyra!!.qualityBadge)
        assertEquals("Hindi", lyra.audioInfo)

        val orion1080 = result.firstOrNull { it.url.endsWith("json/1080.m3u8") }
        val orion720 = result.firstOrNull { it.url.endsWith("json/720.m3u8") }
        assertNotNull(orion1080)
        assertNotNull(orion720)
        assertEquals("1080p", orion1080!!.qualityBadge)
        assertEquals("720p", orion720!!.qualityBadge)
    }

    @Test
    fun registrationPreferencePolicyAndHealthInspectorWireVidRock() = runBlocking {
        assertTrue(StreamPreferencePolicy.DEFAULT_PROVIDER_ORDER.contains(VidRockProvider.PROVIDER_ID))
        assertEquals("VidRock", RemoteJsProviderRunner.displayNameForProvider("vidrock"))

        VidRockProvider.extractionOverrideForTest = { _, _, _, _, _ ->
            listOf(
                StreamItem(
                    url = "https://cdn.vidrock.mock/astra/master.m3u8",
                    mediaType = StreamMediaType.HLS,
                    providerId = VidRockProvider.PROVIDER_ID,
                    providerName = VidRockProvider.PROVIDER_NAME,
                    serverName = "VidRock Astra · 1080p/720p/360p",
                    qualityBadge = "1080p"
                )
            )
        }

        val report = ProviderHealthInspector.evaluateExtractedStreams(
            providerId = "vidrock",
            streams = VidRockProvider.extractStreams(27205, "Inception", false, 1, 1),
            timedOut = false,
            errorMessage = null,
            cdnProbe = { stream ->
                com.oam.zenithmovies.streaming.engine.StreamFastArbiter.ProbeResult(stream, isHealthy = true, latencyMs = 110L)
            }
        )
        assertEquals(ProviderHealthStatus.HEALTHY, report.status)
        assertEquals("vidrock", report.providerId)
        assertEquals(1, report.streamCount)
    }
}
