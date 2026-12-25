package com.oam.zenithmovies.data.provider

import com.oam.zenithmovies.core.network.AntiCensorshipDns
import com.oam.zenithmovies.data.repository.StreamingSourceMode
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
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicInteger

class FreekzProviderTest {

    @After
    fun tearDown() {
        FreekzProvider.resetForTest()
        MultiProviderResolver.clearAllEmbedProbeStateForTest()
        MultiProviderResolver.enabledProviderOrderOverrideForTest = null
        MultiProviderResolver.streamingSourceModeOverrideForTest = null
        MultiProviderResolver.autoFallbackToOttOverrideForTest = null
        MultiProviderResolver.metadataResolverOverrideForTest = null
        ProviderCloudSupport.resetForTest()
        StreamCacheManager.clear()
        AntiCensorshipDns.clearCacheForTest()
    }

    @Test
    fun refreshesInvalidatedTokenAndParsesStringResolutionsWithoutDroppingStreams() = runBlocking {
        val searchCalls = AtomicInteger(0)
        val jsonMedia = "application/json; charset=utf-8".toMediaType()
        val fakeClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                fun reply(code: Int, body: String, setCookie: String? = null): Response {
                    return Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(code)
                        .message(if (code == 200) "OK" else "Error")
                        .apply {
                            if (setCookie != null) addHeader("Set-Cookie", setCookie)
                        }
                        .body(body.toResponseBody(jsonMedia))
                        .build()
                }
                when {
                    path.endsWith("/country-code") -> {
                        val tokNum = searchCalls.get() + 1
                        reply(200, """{"code":0,"data":{"country":"IN"}}""", "token=cookie_tok_$tokNum; Path=/; HttpOnly")
                    }
                    path.endsWith("/subject/search") -> {
                        val attempt = searchCalls.incrementAndGet()
                        val auth = req.header("Authorization").orEmpty()
                        if (attempt == 1 && auth == "Bearer cookie_tok_1") {
                            reply(400, """{"code":400,"reason":"PARAMS_ERROR","message":"invalid token"}""")
                        } else {
                            reply(
                                200,
                                """
                                {
                                  "code": 0,
                                  "data": {
                                    "items": [
                                      {
                                        "subjectId": "777",
                                        "title": "Panchayat [Hindi] S1-S5",
                                        "detailPath": "panchayat-hindi",
                                        "subjectType": 2,
                                        "releaseDate": "2020-03-05",
                                        "corner": "Hindi",
                                        "hasResource": true
                                      }
                                    ]
                                  }
                                }
                                """.trimIndent()
                            )
                        }
                    }
                    path.endsWith("/subject/play") -> {
                        reply(
                            200,
                            """
                            {
                              "code": 0,
                              "data": {
                                "streams": [
                                  {"url": "https://cdn.example/panchayat-1080.mp4", "resolutions": "1080p"},
                                  {"url": "https://cdn.example/panchayat-480.mp4", "resolutions": "480"}
                                ]
                              }
                            }
                            """.trimIndent()
                        )
                    }
                    path.endsWith("/subject/download") -> {
                        reply(
                            200,
                            """
                            {
                              "code": 0,
                              "data": {
                                "downloads": [
                                  {"url": "https://cdn.example/panchayat-4k.mp4", "resolution": "4K"}
                                ],
                                "captions": [
                                  {"url": "https://subs.example/en.vtt", "lan": "en", "lanName": "English"}
                                ]
                              }
                            }
                            """.trimIndent()
                        )
                    }
                    else -> reply(404, """{"code":404}""")
                }
            })
            .build()

        ProviderCloudSupport.applyRemoteServerConfig(
            com.oam.zenithmovies.data.remoteconfig.RemoteDefaultServersConfig(
                providerUrls = mapOf(
                    "freekz_api" to "https://mock.freekz.local/wefeed-h5api-bff",
                    "freekz_host" to "mzfi.me"
                )
            )
        )
        FreekzProvider.httpClientOverrideForTest = fakeClient

        val streams = FreekzProvider.extractStreams(
            title = "Panchayat",
            year = "2020",
            isTv = true,
            season = 1,
            episode = 1
        )

        assertEquals(2, searchCalls.get())
        assertEquals(3, streams.size)
        assertEquals(listOf("1080p", "480p", "4K"), streams.map { it.qualityBadge })
        assertEquals(1, streams.first().subtitles.size)
        assertEquals("https://mzfi.me/", streams.first().headers["Referer"])
    }

    @Test
    fun multiProviderResolverDoesNotFallbackToOttWhenFreekzReturnsStreams() = runBlocking {
        MultiProviderResolver.streamingSourceModeOverrideForTest = StreamingSourceMode.MULTI_CLOUD
        MultiProviderResolver.enabledProviderOrderOverrideForTest = listOf("freekz")
        MultiProviderResolver.autoFallbackToOttOverrideForTest = true
        MultiProviderResolver.metadataResolverOverrideForTest = { tmdbId, title, isTv, season, episode ->
            MultiProviderResolver.ResolvedMediaMeta(
                tmdbId = tmdbId,
                imdbId = "tt1375666",
                title = title,
                year = "2010",
                releaseDate = "2010-07-16",
                isTv = isTv,
                season = season,
                episode = episode
            )
        }
        FreekzProvider.extractionOverrideForTest = { _, _, _, _, _ ->
            listOf(
                StreamItem(
                    url = "https://bcdnxw.hakunaymatata.com/test/inception.mp4",
                    headers = mapOf("User-Agent" to "libmpv", "Referer" to "https://mzfi.me/"),
                    mediaType = StreamMediaType.PROGRESSIVE,
                    providerId = "freekz",
                    providerName = "Freekz StreamHub",
                    serverName = "StreamHub 1080p",
                    qualityBadge = "1080p",
                    isDirectFile = true
                )
            )
        }

        val resolved = MultiProviderResolver.resolveAllStreams(
            tmdbId = 27205,
            initialTitle = "Inception",
            isTv = false,
            season = 1,
            episode = 1,
            onFirstStream = {},
            onStreamsUpdated = {}
        )

        assertFalse(resolved.isEmpty())
        assertTrue(resolved.all { it.providerId == "freekz" })
    }

    @Test
    fun dnsReachabilityRankingDemotesTimedOutEdgesAndPreservesFallbackOrder() {
        val dead1 = InetAddress.getByName("49.213.20.140")
        val dead2 = InetAddress.getByName("49.213.20.132")
        val slowLive = InetAddress.getByName("45.253.245.108")
        val fastLive = InetAddress.getByName("49.213.20.138")

        val ranked = AntiCensorshipDns.rankReachableAddresses(
            listOf(dead1, slowLive, dead2, fastLive)
        ) { addr ->
            when (addr) {
                fastLive -> 100_000_000L
                slowLive -> 390_000_000L
                else -> null
            }
        }

        assertEquals(listOf(fastLive, slowLive, dead1, dead2), ranked)

        val allFailed = AntiCensorshipDns.rankReachableAddresses(listOf(dead1, dead2)) { null }
        assertEquals(listOf(dead1, dead2), allFailed)
    }

    @Test
    fun streamFastArbiterPreservesFreekzRefererHeader() {
        val freekzStream = StreamItem(
            url = "https://bcdnxw.hakunaymatata.com/resource/sample.mp4",
            headers = mapOf("User-Agent" to "libmpv", "Referer" to "https://mzfi.me/"),
            mediaType = StreamMediaType.PROGRESSIVE,
            providerId = "freekz",
            providerName = "Freekz StreamHub",
            serverName = "StreamHub 1080p",
            qualityBadge = "1080p"
        )
        val req = StreamFastArbiter.buildProbeRequest(freekzStream, "bytes=0-65535")
        assertEquals("https://mzfi.me/", req.header("Referer"))
        assertEquals("libmpv", req.header("User-Agent"))
    }

    @Test
    fun buildSearchQueriesAndSelectBestCandidatesHandleColonsAndSequels() {
        val queries = FreekzProvider.buildSearchQueries("Pushpa 2: The Rule")
        assertTrue(queries.contains("Pushpa 2: The Rule"))
        assertTrue(queries.contains("Pushpa 2"))

        val candidates = listOf(
            FreekzProvider.SubjectCandidate("10", "Pushpa: The Rise", "pushpa-1", 1, "2021-12-17", "", true),
            FreekzProvider.SubjectCandidate("20", "Pushpa 2: RELOADED [Hindi]", "pushpa-2-reloaded", 1, "2025-01-18", "Hindi", true)
        )
        val picked = FreekzProvider.selectBestCandidates(candidates, "Pushpa 2: The Rule", "2024", isTv = false, season = 1)
        assertEquals(listOf("20"), picked.map { it.subjectId })
    }

    @Test
    fun filtersOut22SecondNoticeAdClipAndReturnsRealDownloads() = runBlocking {
        val jsonMedia = "application/json; charset=utf-8".toMediaType()
        val fakeClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                fun reply(code: Int, body: String, setCookie: String? = null): Response =
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(code)
                        .message("OK")
                        .apply { if (setCookie != null) addHeader("Set-Cookie", setCookie) }
                        .body(body.toResponseBody(jsonMedia))
                        .build()

                when {
                    path.endsWith("/country-code") ->
                        reply(200, """{"code":0}""", "token=tok_endgame; Path=/")
                    path.endsWith("/subject/search") ->
                        reply(
                            200,
                            """{"code":0,"data":{"items":[{"subjectId":"4570768632724293216","title":"Avengers: Endgame [Hindi]","detailPath":"avengers-endgame-hindi-063cYYsaEr5","subjectType":1,"releaseDate":"2019-04-26","duration":10860,"corner":"Hindi","hasResource":true}]}}"""
                        )
                    path.endsWith("/subject/play") ->
                        reply(
                            200,
                            """{"code":0,"data":{"streams":[{"format":"MP4","id":"1","url":"https://macdn.aoneroom.com/other/2026/10/10/80da52722ee7de7a4303290af6783424.mp4","resolutions":"","size":"824720","duration":23,"vipLocked":false}]}}"""
                        )
                    path.endsWith("/subject/download") ->
                        reply(
                            200,
                            """{"code":0,"data":{"downloads":[{"format":"MP4","resolution":720,"size":"840936370","duration":5239,"vipLocked":false,"url":"https://bcdnw.hakunaymatata.com/vegamovies/98fe.mp4?sign=1"},{"format":"MP4","resolution":480,"size":"1663473572","duration":10926,"vipLocked":false,"url":"https://bcdnw.hakunaymatata.com/vegamovies/13e5.mp4?sign=2"},{"format":"MP4","resolution":1080,"size":"2717479074","duration":10871,"vipLocked":true,"url":""}],"captions":[]}}"""
                        )
                    else -> reply(404, """{"code":404}""")
                }
            })
            .build()

        ProviderCloudSupport.applyRemoteServerConfig(
            com.oam.zenithmovies.data.remoteconfig.RemoteDefaultServersConfig(
                providerUrls = mapOf(
                    "freekz_api" to "https://mock.freekz.local/wefeed-h5api-bff",
                    "freekz_host" to "mzfi.me"
                )
            )
        )
        FreekzProvider.httpClientOverrideForTest = fakeClient

        val streams = FreekzProvider.extractStreams(
            title = "Avengers: Endgame",
            year = "2019",
            isTv = false,
            season = 1,
            episode = 1
        )

        assertEquals(2, streams.size)
        assertTrue(streams.none { it.url.contains("/other/") || it.url.contains("macdn.aoneroom.com") })
        assertEquals(listOf("720p", "480p"), streams.map { it.qualityBadge })
        assertEquals("Fast-DL 720p", streams[0].serverName)
    }
}
