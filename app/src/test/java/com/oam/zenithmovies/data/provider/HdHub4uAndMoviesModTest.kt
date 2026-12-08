package com.oam.zenithmovies.data.provider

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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.util.Base64

class HdHub4uAndMoviesModTest {

    @Before
    fun setUp() {
        StreamCacheManager.clear()
        MultiProviderResolver.clearAllEmbedProbeStateForTest()
        MovieBoxWebProvider.resetForTest()
        VidLinkProvider.extractionOverrideForTest = null
        VidFastProvider.extractionOverrideForTest = null
    }

    @After
    fun tearDown() {
        StreamCacheManager.clear()
        MultiProviderResolver.clearAllEmbedProbeStateForTest()
        MovieBoxWebProvider.resetForTest()
        VidLinkProvider.extractionOverrideForTest = null
        VidFastProvider.extractionOverrideForTest = null
    }

    private fun rot13(input: String): String = buildString(input.length) {
        for (ch in input) {
            append(
                when (ch) {
                    in 'A'..'Z' -> ('A'.code + (ch.code - 'A'.code + 13) % 26).toChar()
                    in 'a'..'z' -> ('a'.code + (ch.code - 'a'.code + 13) % 26).toChar()
                    else -> ch
                }
            )
        }
    }

    private fun encodeSRedirect(targetUrl: String): String {
        val innerB64 = Base64.getEncoder().encodeToString(targetUrl.toByteArray(StandardCharsets.UTF_8))
        val json = """{"o":"$innerB64"}"""
        val jsonB64 = Base64.getEncoder().encodeToString(json.toByteArray(StandardCharsets.UTF_8))
        val rot = rot13(jsonB64)
        val midB64 = Base64.getEncoder().encodeToString(rot.toByteArray(StandardCharsets.UTF_8))
        return Base64.getEncoder().encodeToString(midB64.toByteArray(StandardCharsets.UTF_8))
    }

    private fun htmlResponse(req: okhttp3.Request, body: String, code: Int = 200, vararg setCookies: String): Response {
        val builder = Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code == 200) "OK" else "Error")
            .body(body.toResponseBody("text/html; charset=utf-8".toMediaType()))
        setCookies.forEach { builder.addHeader("Set-Cookie", it) }
        return builder.build()
    }

    private fun jsonResponse(req: okhttp3.Request, body: String): Response {
        return Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(body.toResponseBody("application/json; charset=utf-8".toMediaType()))
            .build()
    }

    @Test
    fun hdHub4uDecodesSRedirectPayloadChain() {
        val expected = "https://hblinks.lol/archives/112233"
        val encoded = encodeSRedirect(expected)

        val decoded = HdHub4uProvider.decodeSRedirectPayload(encoded)

        assertEquals(expected, decoded)
    }

    @Test
    fun hdHub4uExtractStreamsResolvesChalZindagiEndToEnd() = runBlocking {
        val encodedHblinks = encodeSRedirect("https://hblinks.lol/archives/998877")
        val seenHdbCookie = mutableListOf<String?>()

        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                when {
                    url.startsWith("https://pingora.mock/search") && url.contains("q=tt27425654") -> {
                        seenHdbCookie.add(req.header("Cookie"))
                        jsonResponse(
                            req,
                            """
                            {
                              "hits": [
                                {
                                  "document": {
                                    "post_title": "Chal Zindagi (2023) Hindi Full Movie WEB-DL",
                                    "permalink": "/chal-zindagi-2023/",
                                    "imdb_id": "tt27425654"
                                  }
                                }
                              ]
                            }
                            """.trimIndent()
                        )
                    }

                    url == "https://hdhub.mock/chal-zindagi-2023/" -> {
                        seenHdbCookie.add(req.header("Cookie"))
                        htmlResponse(
                            req,
                            """
                            <html><body><div class="page-body">
                              <p><a href="https://greenmotors.club/?id=cz2023">1080p WEB-DL Hindi</a></p>
                            </div></body></html>
                            """.trimIndent()
                        )
                    }

                    url == "https://greenmotors.club/?id=cz2023" -> {
                        htmlResponse(
                            req,
                            """<html><script>var reurl = "/r?id=step2";</script></html>"""
                        )
                    }

                    url == "https://greenmotors.club/r?id=step2" -> {
                        htmlResponse(
                            req,
                            """<html><script>s('o','$encodedHblinks',180);</script></html>"""
                        )
                    }

                    url == "https://hblinks.lol/archives/998877" -> {
                        htmlResponse(
                            req,
                            """
                            <html><body>
                              <a href="https://pub-chal.r2.dev/Chal.Zindagi.2023.1080p.mkv">Direct CDN</a>
                              <a href="https://hubcloud.mov/drive/chal123">HubCloud</a>
                            </body></html>
                            """.trimIndent()
                        )
                    }

                    else -> htmlResponse(req, "Not found: $url", code = 404)
                }
            }
            .build()

        HdHub4uProvider.httpClientOverrideForTest = mockClient
        HdHub4uProvider.baseUrlOverrideForTest = "https://hdhub.mock"
        HdHub4uProvider.pingoraSearchUrlOverrideForTest = "https://pingora.mock/search"
        ProviderCloudSupport.cloudResolverOverrideForTest = { candidate, _, _ ->
            assertEquals("https://hubcloud.mov/drive/chal123", candidate.downloadUrl)
            listOf(
                ProviderCloudSupport.buildDirectStream(
                    url = "https://cfstorage.mock/Chal.Zindagi.2023.1080p.mkv",
                    serverName = "CF Storage",
                    title = "Chal Zindagi (2023) Hindi",
                    qualityBadge = candidate.qualityBadge,
                    providerId = "hdhub4u",
                    providerName = "HDHub4u"
                )
            )
        }

        val emitted = mutableListOf<StreamItem>()
        val streams = HdHub4uProvider.extractStreams(
            imdbId = "tt27425654",
            title = "Chal Zindagi",
            year = "2023",
            isTv = false,
            season = 0,
            episode = 0,
            onStreamFound = { emitted.add(it) }
        )

        assertTrue(seenHdbCookie.isNotEmpty())
        assertTrue(seenHdbCookie.all { it == "xla=s4t" })
        assertEquals(2, streams.size)
        assertEquals(2, emitted.size)
        assertTrue(streams.any { it.serverName == "HubCdn" && it.url == "https://pub-chal.r2.dev/Chal.Zindagi.2023.1080p.mkv" })
        assertTrue(streams.any { it.serverName == "CF Storage" && it.url == "https://cfstorage.mock/Chal.Zindagi.2023.1080p.mkv" })
        assertTrue(streams.all { it.providerId == "hdhub4u" && it.qualityBadge == "1080p" })
    }

    @Test
    fun hdHub4uExtractTvEpisodeSelectsTargetEpisodeLinks() = runBlocking {
        val postHtml = """
            <html><body><div class="page-body">
              <h3>EPiSODE 1 Links</h3>
              <p><a href="https://hubdrive.space/file/ep1">1080p HubDrive</a></p>
              <h3>EPiSODE 2 Links</h3>
              <p><a href="https://hubdrive.space/file/ep2">720p HubDrive</a></p>
            </div></body></html>
        """.trimIndent()

        val links = HdHub4uProvider.extractTvReleaseLinks(
            html = postHtml,
            postUrl = "https://hdhub.mock/sample-show/",
            targetEpisode = 2,
            targetSeason = 1
        )

        assertEquals(1, links.size)
        assertEquals("https://hubdrive.space/file/ep2", links.first().url)
        assertEquals("720p", links.first().qualityBadge)
    }

    @Test
    fun moviesModExtractStreamsUnwrapsThenaukriaddaAndDriveseedEndToEnd() = runBlocking {
        val cookieSawToken = mutableListOf<String?>()

        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                val bodyStr = Buffer().apply { req.body?.writeTo(this) }.readUtf8()

                when {
                    url == "https://moviesmod.mock/search/Chal%20Zindagi/page/1/" -> {
                        htmlResponse(
                            req,
                            """
                            <html><body><div class="post-cards">
                              <article>
                                <a href="https://moviesmod.mock/download-chal-zindagi-2023/" title="Download Chal Zindagi (2023) Hindi Full Movie">Chal Zindagi</a>
                              </article>
                            </div></body></html>
                            """.trimIndent()
                        )
                    }

                    url == "https://moviesmod.mock/download-chal-zindagi-2023/" -> {
                        htmlResponse(
                            req,
                            """
                            <html><body>
                              <h3>1080p WEB-DL Hindi [1.8GB]</h3>
                              <p><a class="maxbutton-download-links" href="https://links.modpro.blog/archives/cz2023">Download Links</a></p>
                            </body></html>
                            """.trimIndent()
                        )
                    }

                    url == "https://links.modpro.blog/archives/cz2023" -> {
                        htmlResponse(
                            req,
                            """
                            <html><body>
                              <h3>DriveSeed</h3>
                              <a class="maxbutton" href="https://en.thenaukriadda.in/?sid=s123">Download Now</a>
                            </body></html>
                            """.trimIndent()
                        )
                    }

                    url == "https://en.thenaukriadda.in/?sid=s123" && req.method == "GET" -> {
                        htmlResponse(
                            req,
                            """
                            <html><body>
                              <form id="lp-land" action="https://en.thenaukriadda.in/step2">
                                <input type="hidden" name="_lp_http" value="lp_secret_1" />
                              </form>
                            </body></html>
                            """.trimIndent(),
                            setCookies = arrayOf("PHPSESSID=sess1; path=/")
                        )
                    }

                    url == "https://en.thenaukriadda.in/step2" && req.method == "POST" && bodyStr.contains("_lp_http=lp_secret_1") -> {
                        htmlResponse(
                            req,
                            """
                            <html><body>
                              <form id="lp-s1-form" action="https://en.thenaukriadda.in/article-page/">
                                <input type="hidden" name="verify_key" value="vk_99" />
                              </form>
                            </body></html>
                            """.trimIndent()
                        )
                    }

                    url == "https://en.thenaukriadda.in/article-page/" && req.method == "POST" && bodyStr.contains("verify_key=vk_99") -> {
                        htmlResponse(
                            req,
                            """<html><script>sc("tok99","val88");</script></html>"""
                        )
                    }

                    url == "https://en.thenaukriadda.in/?lp_go=tok99" -> {
                        cookieSawToken.add(req.header("Cookie"))
                        htmlResponse(
                            req,
                            """<html><script>window.location.replace("https://driveseed.pro/file/cz2023");</script></html>"""
                        )
                    }

                    url == "https://driveseed.pro/file/cz2023" -> {
                        htmlResponse(
                            req,
                            """
                            <html><body>
                              <a class="btn-danger" href="https://fastcdn.driveseed.pro/go?url=https%3A%2F%2Finstant.mock%2FChalZindagi.1080p.mkv">Instant Download</a>
                            </body></html>
                            """.trimIndent()
                        )
                    }

                    url == "https://driveseed.pro/zfile/cz2023" -> {
                        htmlResponse(
                            req,
                            """
                            <html><body>
                              <a href="https://resume-worker.workers.dev/ChalZindagi.1080p.mkv">Resume Cloud</a>
                            </body></html>
                            """.trimIndent()
                        )
                    }

                    else -> htmlResponse(req, "Not found: $url", code = 404)
                }
            }
            .build()

        MoviesModProvider.httpClientOverrideForTest = mockClient
        MoviesModProvider.baseUrlOverrideForTest = "https://moviesmod.mock"

        val emitted = mutableListOf<StreamItem>()
        val streams = MoviesModProvider.extractStreams(
            imdbId = "tt27425654",
            title = "Chal Zindagi",
            year = "2023",
            isTv = false,
            season = 0,
            episode = 0,
            onStreamFound = { emitted.add(it) }
        )

        assertTrue(cookieSawToken.singleOrNull()?.contains("tok99=val88") == true)
        assertEquals(2, streams.size)
        assertEquals(2, emitted.size)
        assertTrue(streams.any { it.serverName == "ResumeCloud" && it.url == "https://resume-worker.workers.dev/ChalZindagi.1080p.mkv" })
        assertTrue(streams.any { it.serverName == "Instant Download" && it.url == "https://instant.mock/ChalZindagi.1080p.mkv" })
        assertTrue(streams.all { it.providerId == "moviesmod" && it.qualityBadge == "1080p" })
    }

    @Test
    fun moviesModSkipsCleanlyOnCloudflareChallenge() = runBlocking {
        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                htmlResponse(
                    chain.request(),
                    """<html><head><title>Just a moment...</title></head><body><form id="challenge-form"></form></body></html>""",
                    code = 200
                )
            }
            .build()

        MoviesModProvider.httpClientOverrideForTest = mockClient
        MoviesModProvider.baseUrlOverrideForTest = "https://moviesmod.mock"

        val streams = MoviesModProvider.extractStreams(
            imdbId = "tt27425654",
            title = "Chal Zindagi",
            year = "2023",
            isTv = false,
            season = 0,
            episode = 0
        )

        assertTrue(streams.isEmpty())
    }

    @Test
    fun multiProviderResolverUsesHdHub4uAndMoviesModWhenPrimaryReturnsEmpty() = runBlocking {
        var tier1Called = false
        var hdHubCalled = false
        var moviesModCalled = false
        var vidLinkCalled = false
        var vidFastCalled = false
        var firstEmitted: StreamItem? = null

        MultiProviderResolver.metadataResolverOverrideForTest = { tmdbId, initialTitle, isTv, season, episode ->
            MultiProviderResolver.ResolvedMediaMeta(
                tmdbId = tmdbId,
                imdbId = "tt27425654",
                title = initialTitle,
                year = "2023",
                releaseDate = "2023-05-26",
                isTv = isTv,
                season = season,
                episode = episode
            )
        }

        MultiProviderResolver.primaryExtractorOverrideForTest = { _, _, _, _, _, _, _ ->
            tier1Called = true
            emptyList()
        }

        MultiProviderResolver.hdHubExtractorOverrideForTest = { _, _, _, _, _, _, onStreamFound ->
            hdHubCalled = true
            val item = ProviderCloudSupport.buildDirectStream(
                url = "https://hdhub-cf.mock/chal-zindagi-1080p.mkv",
                serverName = "CF Storage",
                title = "Chal Zindagi (2023) Hindi",
                qualityBadge = "1080p",
                providerId = "hdhub4u",
                providerName = "HDHub4u"
            )
            onStreamFound(item)
            listOf(item)
        }

        MultiProviderResolver.moviesModExtractorOverrideForTest = { _, _, _, _, _, _, onStreamFound ->
            moviesModCalled = true
            val item = ProviderCloudSupport.buildDirectStream(
                url = "https://moviesmod-resume.mock/chal-zindagi-1080p.mkv",
                serverName = "ResumeCloud",
                title = "Chal Zindagi (2023) Hindi",
                qualityBadge = "1080p",
                providerId = "moviesmod",
                providerName = "MoviesMod"
            )
            onStreamFound(item)
            listOf(item)
        }

        VidLinkProvider.extractionOverrideForTest = { _, _, _, _, _ ->
            vidLinkCalled = true
            emptyList()
        }
        VidFastProvider.extractionOverrideForTest = { _, _, _, _, _ ->
            vidFastCalled = true
            emptyList()
        }
        MovieBoxWebProvider.baseUrlOverrideForTest = "https://moviebox.unused"

        val resolved = MultiProviderResolver.resolveAllStreams(
            tmdbId = 9992023,
            initialTitle = "Chal Zindagi",
            isTv = false,
            season = 0,
            episode = 0,
            imdbId = "tt27425654",
            releaseYear = "2023",
            includeBackgroundEmbeds = false,
            onFirstStream = { firstEmitted = it },
            onStreamsUpdated = {}
        )

        assertTrue(tier1Called)
        assertTrue(hdHubCalled)
        assertTrue(moviesModCalled)
        assertFalse(vidLinkCalled)
        assertFalse(vidFastCalled)
        assertTrue(firstEmitted != null)
        assertEquals(2, resolved.size)
        assertTrue(resolved.any { it.providerId == "hdhub4u" })
        assertTrue(resolved.any { it.providerId == "moviesmod" })
    }
}
