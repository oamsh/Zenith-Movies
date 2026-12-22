package com.oam.zenithmovies.data.provider

import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicInteger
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
        HdHub4uProvider.resetForTest()
        ProviderCloudSupport.resetForTest()
    }

    @After
    fun tearDown() {
        StreamCacheManager.clear()
        MultiProviderResolver.clearAllEmbedProbeStateForTest()
        MovieBoxWebProvider.resetForTest()
        VidLinkProvider.extractionOverrideForTest = null
        VidFastProvider.extractionOverrideForTest = null
        HdHub4uProvider.resetForTest()
        ProviderCloudSupport.resetForTest()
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
    fun moviesModFallsBackToSitemapWhenSearchIsCloudflareChallengedAndHandlesEncodedCookie() = runBlocking {
        val seenCookies = mutableListOf<String?>()
        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                val bodyStr = Buffer().apply { req.body?.writeTo(this) }.readUtf8()
                when {
                    url.contains("/search/") -> htmlResponse(req, "<html><title>Just a moment...</title></html>", code = 403)
                    url == "https://moviesmod.mock/sitemap_index.xml" -> htmlResponse(
                        req,
                        """<sitemapindex><sitemap><loc>https://moviesmod.mock/post-sitemap7.xml</loc></sitemap></sitemapindex>"""
                    )
                    url == "https://moviesmod.mock/post-sitemap7.xml" -> htmlResponse(
                        req,
                        """<urlset><url><loc>https://moviesmod.mock/download-inception-2010-hindi-480p-720p-1080p/</loc></url></urlset>"""
                    )
                    url == "https://moviesmod.mock/download-inception-2010-hindi-480p-720p-1080p/" -> htmlResponse(
                        req,
                        """
                        <html><body>
                          <h3>1080p WEB-DL</h3>
                          <p><a class="maxbutton-download-links" href="https://en.thenaukriadda.in/?sid=inc1">Download</a></p>
                        </body></html>
                        """.trimIndent()
                    )
                    url == "https://en.thenaukriadda.in/?sid=inc1" && req.method == "GET" -> htmlResponse(
                        req,
                        """<html><form id="lp-land" action="https://en.thenaukriadda.in/step2"><input name="_lp_http" value="tok1" /></form></html>"""
                    )
                    url == "https://en.thenaukriadda.in/step2" && bodyStr.contains("_lp_http=tok1") -> htmlResponse(
                        req,
                        """<html><form id="lp-s1-form" action="https://en.thenaukriadda.in/article/"><input name="k" value="v1" /></form></html>"""
                    )
                    url == "https://en.thenaukriadda.in/article/" && bodyStr.contains("k=v1") -> htmlResponse(
                        req,
                        """
                        <html><script>
                          bg.setAttribute('href',"https:\/\/en.thenaukriadda.in\/?lp_go=lp-abc&google_ads_rewards=1217");
                          sc("lp-abc",encodeURIComponent("a\/b+c="),60);
                        </script></html>
                        """.trimIndent()
                    )
                    url == "https://en.thenaukriadda.in/?lp_go=lp-abc&google_ads_rewards=1217" -> {
                        seenCookies.add(req.header("Cookie"))
                        htmlResponse(
                            req,
                            """<html><script>setTimeout(function(){window.location.replace("https:\/\/worker-cdn.workers.dev\/Inception.2010.1080p.mkv");},350);</script></html>"""
                        )
                    }
                    else -> htmlResponse(req, "Not found: $url", code = 404)
                }
            }
            .build()

        MoviesModProvider.httpClientOverrideForTest = mockClient
        MoviesModProvider.baseUrlOverrideForTest = "https://moviesmod.mock"

        val streams = MoviesModProvider.extractStreams(
            imdbId = "tt1375666",
            title = "Inception",
            year = "2010",
            isTv = false,
            season = 0,
            episode = 0
        )

        assertTrue(seenCookies.singleOrNull()?.contains("lp-abc=a%2Fb%2Bc%3D") == true)
        assertEquals(1, streams.size)
        assertEquals("https://worker-cdn.workers.dev/Inception.2010.1080p.mkv", streams[0].url)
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

    @Test
    fun multiProviderResolverSortStreamsRanks4KAbove1080p() {
        val stream1080 = ProviderCloudSupport.buildDirectStream(
            url = "https://cf.mock/drishyam-1080p.mkv",
            serverName = "CF Storage",
            title = "Drishyam The Conclusion 2026 1080p Hindi",
            qualityBadge = "1080p",
            providerId = "hdhub4u",
            providerName = "HDHub4u"
        )
        val stream720 = ProviderCloudSupport.buildDirectStream(
            url = "https://cf.mock/drishyam-720p.mkv",
            serverName = "CF Storage",
            title = "Drishyam The Conclusion 2026 720p Hindi",
            qualityBadge = "720p",
            providerId = "hdhub4u",
            providerName = "HDHub4u"
        )
        val stream4K = ProviderCloudSupport.buildDirectStream(
            url = "https://cf.mock/drishyam-4k.mkv",
            serverName = "CF Storage",
            title = "Drishyam The Conclusion 2026 4K 2160p Hindi",
            qualityBadge = "4K",
            providerId = "hdhub4u",
            providerName = "HDHub4u"
        )

        val sorted = MultiProviderResolver.sortStreams(
            streams = listOf(stream720, stream1080, stream4K),
            preferredServer = null,
            preferredAudio = "Hindi"
        )

        assertEquals(listOf("4K", "1080p", "720p"), sorted.map { it.qualityBadge })
    }

    @Test
    fun hdHub4uDiversifiesReleaseLinksAcross4k1080p720pAnd480p() {
        val drishyamLikeHtml = """
            <html><body><div class="page-body">
              <p><a href="https://hubcdn.club/file/p480">480p [520MB]</a></p>
              <p><a href="https://hubdrive.blog/file/p720a">720p HEVC [880MB]</a></p>
              <p><a href="https://greenmotors.club/?id=p720b">720p 10Bit HEVC [1GB]</a></p>
              <p><a href="https://hubdrive.blog/file/p1080a">1080p HEVC [2GB]</a></p>
              <p><a href="https://greenmotors.club/?id=p1080b">1080p 10Bit HEVC [2.3GB]</a></p>
              <p><a href="https://greenmotors.club/?id=p1080c">1080p x264 [3GB]</a></p>
              <p><a href="https://hubdrive.blog/file/p1080d">1080p WEB-DL [5.7GB]</a></p>
              <p><a href="https://hubdrive.blog/file/p4k">4K [2160p SDR WEB-DL - 16.8GB]</a></p>
              <p><a href="/other-movie-2026-4k-1080p-full-movie/">Other Movie 4K 1080p</a></p>
            </div></body></html>
        """.trimIndent()

        val extracted = HdHub4uProvider.extractMovieReleaseLinks(
            html = drishyamLikeHtml,
            postUrl = "https://new17.hdhub4u.cl/drishyam-the-conclusion-2026-hindi-webrip-full-movie/"
        )

        assertFalse(extracted.any { it.url.contains("other-movie") })
        assertEquals("4K", extracted.first().qualityBadge)

        val picked = HdHub4uProvider.selectDiversifiedQualityLinks(extracted, maxTotal = 6)
        assertEquals(1, picked.count { it.qualityBadge == "4K" })
        assertTrue(picked.count { it.qualityBadge == "1080p" } >= 2)
        assertEquals(1, picked.count { it.qualityBadge == "720p" })
        assertEquals(1, picked.count { it.qualityBadge == "480p" })
    }

    @Test
    fun nativePlayerEngineNormalizesCinemaResolutionLabels() {
        assertEquals(
            "1080p",
            com.oam.zenithmovies.streaming.player.NativePlayerEngine.formatStandardResolutionLabel(1920, 804)
        )
        assertEquals(
            "4K",
            com.oam.zenithmovies.streaming.player.NativePlayerEngine.formatStandardResolutionLabel(3840, 1608)
        )
        assertEquals(
            "720p",
            com.oam.zenithmovies.streaming.player.NativePlayerEngine.formatStandardResolutionLabel(1280, 536)
        )
    }

    @Test
    fun hdHub4uUnwrapsHubDriveSkippingSidebarHomepageLogoFor4K() = runBlocking {
        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                when (req.url.toString()) {
                    "https://hubdrive.blog/file/2976112207" -> htmlResponse(
                        req,
                        """
                        <html><body>
                          <a class="sidebar-brand" href="https://hubdrive.blog">HubDrive</a>
                          <h5><a class="btn btn-primary btn-user btn-success1" href="https://hubcloud.mov/drive/uy21qla1uhkh7kf">[HubCloud Server]</a></h5>
                        </body></html>
                        """.trimIndent()
                    )

                    "https://hubdrive.blog" -> htmlResponse(req, "<html><body>Homepage without links</body></html>")
                    else -> htmlResponse(req, "Not found", code = 404)
                }
            }
            .build()

        HdHub4uProvider.httpClientOverrideForTest = mockClient
        ProviderCloudSupport.cloudResolverOverrideForTest = { candidate, _, _ ->
            assertEquals("https://hubcloud.mov/drive/uy21qla1uhkh7kf", candidate.downloadUrl)
            listOf(
                ProviderCloudSupport.buildDirectStream(
                    url = "https://r2.mock/Drishyam.2026.4K.mkv",
                    serverName = "CF Storage",
                    title = "Drishyam: The Conclusion 4K",
                    qualityBadge = candidate.qualityBadge,
                    providerId = "hdhub4u",
                    providerName = "HDHub4u"
                )
            )
        }

        val resolved = HdHub4uProvider.resolveLinkToStreams(
            rawLink = "https://hubdrive.blog/file/2976112207",
            postTitle = "Drishyam: The Conclusion (2026)",
            qualityBadge = "4K",
            postUrl = "https://hdhub.mock/drishyam-4k/",
            isTv = false,
            episode = 0
        )

        assertEquals(1, resolved.size)
        assertEquals("4K", resolved.first().qualityBadge)
        assertEquals("https://r2.mock/Drishyam.2026.4K.mkv", resolved.first().url)
    }

    @Test
    fun hdHub4uTvEpisodeSkipsHubDriveWhenHubCloudExistsAndIgnoresHubstreamWatch() = runBlocking {
        val encodedHblinks = encodeSRedirect("https://hblinks.lol/archives/119525")

        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                when {
                    url.startsWith("https://pingora.mock/search") -> jsonResponse(
                        req,
                        """
                        {
                          "hits": [
                            {
                              "document": {
                                "post_title": "Family Full House with Rohit Sharma (Season 1) WEB-DL Hindi",
                                "permalink": "/family-full-house-season-1/",
                                "imdb_id": "tt46182660"
                              }
                            }
                          ]
                        }
                        """.trimIndent()
                    )

                    url == "https://hdhub.mock/family-full-house-season-1/" -> htmlResponse(
                        req,
                        """
                        <html><body><div class="page-body">
                          <h3><a href="https://greenmotors.club/?id=ffh1">EPiSODE 1</a> | <a href="https://hubstream.art/#hrp9a6">WATCH</a></h3>
                          <h3><a href="https://greenmotors.club/?id=ffh2">EPiSODE 2</a> | <a href="https://hubstream.art/#jw83ir">WATCH</a></h3>
                        </div></body></html>
                        """.trimIndent()
                    )

                    url == "https://greenmotors.club/?id=ffh1" -> htmlResponse(
                        req,
                        """<html><script>s('o','$encodedHblinks',180);</script></html>"""
                    )

                    url == "https://hblinks.lol/archives/119525" -> htmlResponse(
                        req,
                        """
                        <html><body>
                          <h3>480p – <a href="https://hubdrive.blog/file/ep1-480p">Drive</a> | <a href="https://hubcloud.mov/drive/f9zz1fzxiqdvzlj">Direct</a></h3>
                          <h3>720p – <a href="https://hubdrive.blog/file/ep1-720p">Drive</a> | <a href="https://hubcloud.mov/drive/ujuutquyqr1ttaj">Direct</a></h3>
                          <h3>1080p – <a href="https://hubdrive.blog/file/ep1-1080p">Drive</a> | <a href="https://hubcloud.mov/drive/ocfcibqcfj9a1f1">Direct</a></h3>
                        </body></html>
                        """.trimIndent()
                    )

                    else -> htmlResponse(req, "Unexpected request: $url", code = 404)
                }
            }
            .build()

        HdHub4uProvider.httpClientOverrideForTest = mockClient
        HdHub4uProvider.baseUrlOverrideForTest = "https://hdhub.mock"
        HdHub4uProvider.pingoraSearchUrlOverrideForTest = "https://pingora.mock/search"
        ProviderCloudSupport.cloudResolverOverrideForTest = { candidate, _, _ ->
            when {
                candidate.downloadUrl.contains("ocfcibqcfj9a1f1") -> listOf(
                    ProviderCloudSupport.buildDirectStream(
                        url = "https://r2.mock/FFH.S01E01.1080p.mkv",
                        serverName = "CF Storage",
                        title = "Family Full House S01E01",
                        qualityBadge = "1080p",
                        providerId = "hdhub4u",
                        providerName = "HDHub4u"
                    )
                )
                candidate.downloadUrl.contains("ujuutquyqr1ttaj") -> listOf(
                    ProviderCloudSupport.buildDirectStream(
                        url = "https://r2.mock/FFH.S01E01.720p.mkv",
                        serverName = "CF Storage",
                        title = "Family Full House S01E01",
                        qualityBadge = "720p",
                        providerId = "hdhub4u",
                        providerName = "HDHub4u"
                    )
                )
                else -> emptyList()
            }
        }

        val streams = HdHub4uProvider.extractStreams(
            imdbId = "",
            title = "Family Full House with Rohit Sharma",
            year = "2026",
            isTv = true,
            season = 1,
            episode = 1
        )

        assertEquals(2, streams.size)
        assertTrue(streams.any { it.qualityBadge == "1080p" && it.url == "https://r2.mock/FFH.S01E01.1080p.mkv" })
        assertTrue(streams.any { it.qualityBadge == "720p" && it.url == "https://r2.mock/FFH.S01E01.720p.mkv" })
    }

    @Test
    fun providerCloudSupportUnwrapsHbplayAndPromotesT3R2ToCfStorage() {
        val rawDirectR2 = "https://t3.r2.cloudflarestorage.com/hub/Drishyam.4K.mkv"
        val encodedU = Base64.getEncoder().encodeToString(rawDirectR2.toByteArray(StandardCharsets.UTF_8))

        val rawItems = listOf(
            ProviderCloudSupport.buildDirectStream(
                url = "https://hbplay.pages.dev/?u=$encodedU&m=dmlkZW8=&t=dGVzdA==",
                serverName = "CF Worker",
                title = "Drishyam 4K",
                qualityBadge = "4K",
                providerId = "hdhub4u",
                providerName = "HDHub4u"
            ),
            ProviderCloudSupport.buildDirectStream(
                url = "https://pixel.rohitkiskk.workers.dev/?id=abc123",
                serverName = "GDrive (download only)",
                title = "Drishyam 4K",
                qualityBadge = "4K",
                providerId = "hdhub4u",
                providerName = "HDHub4u"
            ),
            ProviderCloudSupport.buildDirectStream(
                url = "https://t3wnam.r2.cloudflarestorage.com/Drishyam.4K.mkv",
                serverName = "GDrive (download only)",
                title = "Drishyam 4K",
                qualityBadge = "4K",
                providerId = "hdhub4u",
                providerName = "HDHub4u"
            )
        )

        val cleaned = ProviderCloudSupport.sanitizeCloudStreams(
            raw = rawItems,
            providerId = "hdhub4u",
            providerName = "HDHub4u",
            verifyPixeldrain = false
        )

        assertEquals(2, cleaned.size)
        assertTrue(cleaned.none { it.url.contains("hbplay.pages.dev") || it.url.contains("pixel.rohitkiskk") })
        assertTrue(cleaned.all { it.serverName == "CF Storage" })
        assertTrue(cleaned.any { it.url == rawDirectR2 })
        assertTrue(cleaned.any { it.url == "https://t3wnam.r2.cloudflarestorage.com/Drishyam.4K.mkv" })
    }

    @Test
    fun hdHub4uTvPreserves4kPackAnd4khdhubCompanionAlongsideEpisodeLinks() = runBlocking {
        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                when (url) {
                    "https://pingora.mock/search?q=Dark&query_by=post_title,category,stars,director,imdb_id&query_by_weights=4,2,2,2,4&sort_by=sort_by_date:desc&limit=15&highlight_fields=none&use_cache=true" ->
                        jsonResponse(
                            req,
                            """{"hits":[{"document":{"post_title":"Dark (Season 1) Hindi 4K 1080p 720p","permalink":"/dark-s1/","imdb_id":"tt5753856"}}]}"""
                        )

                    "https://hdhub.mock/dark-s1/" -> htmlResponse(
                        req,
                        """
                        <html><body><div class="page-body">
                          <h3>4K [2160p] – <a href="https://4khdhub.one/dark-series-mock/">4K | SDR | HEVC</a></h3>
                          <h3>EPiSODE 1</h3>
                          <p><a href="https://hubcloud.mov/drive/darkep1080">1080p</a></p>
                          <h3>EPiSODE 2</h3>
                          <p><a href="https://hubcloud.mov/drive/darkep2">1080p</a></p>
                        </div></body></html>
                        """.trimIndent()
                    )

                    "https://4khdhub.one/dark-series-mock/" -> htmlResponse(
                        req,
                        """
                        <html><body>
                          <h3 class="episode-title">S01 2160p WEB-DL SDR HEVC</h3>
                          <div class="episode-download-item">
                            <div class="episode-file-title">Dark S01E01 2160p NF WEB-DL x265-4kHDHub.com.mkv</div>
                            <div class="episode-file-info"><span class="badge-psa">Episode-01</span></div>
                            <div class="episode-links"><a href="https://hubcloud.mov/drive/dark4kep1">Download HubCloud</a></div>
                          </div>
                          <div class="episode-download-item">
                            <div class="episode-file-title">Dark S01E02 2160p NF WEB-DL x265-4kHDHub.com.mkv</div>
                            <div class="episode-file-info"><span class="badge-psa">Episode-02</span></div>
                            <div class="episode-links"><a href="https://hubcloud.mov/drive/dark4kep2">Download HubCloud</a></div>
                          </div>
                        </body></html>
                        """.trimIndent()
                    )

                    else -> htmlResponse(req, "Not found: $url", code = 404)
                }
            }
            .build()

        HdHub4uProvider.httpClientOverrideForTest = mockClient
        HdHub4uProvider.baseUrlOverrideForTest = "https://hdhub.mock"
        HdHub4uProvider.pingoraSearchUrlOverrideForTest = "https://pingora.mock/search"
        ProviderCloudSupport.cloudResolverOverrideForTest = { candidate, _, _ ->
            when {
                candidate.downloadUrl.contains("dark4kep1") -> listOf(
                    ProviderCloudSupport.buildDirectStream(
                        url = "https://1e944b5039411ad4aa3552df9a08743d.r2.cloudflarestorage.com/hub/Dark.S01E01.2160p.mkv",
                        serverName = "CF Storage",
                        title = candidate.fullTitle,
                        qualityBadge = "4K",
                        providerId = "hdhub4u",
                        providerName = "HDHub4u"
                    )
                )
                candidate.downloadUrl.contains("darkep1080") -> listOf(
                    ProviderCloudSupport.buildDirectStream(
                        url = "https://1c8e2ebb17c55ccc855414dc97ed1e80.r2.cloudflarestorage.com/hub/Dark.S01E01.1080p.mkv",
                        serverName = "CF Storage",
                        title = candidate.fullTitle,
                        qualityBadge = "1080p",
                        providerId = "hdhub4u",
                        providerName = "HDHub4u"
                    )
                )
                else -> emptyList()
            }
        }

        val streams = HdHub4uProvider.extractStreams(
            imdbId = "",
            title = "Dark",
            year = "2017",
            isTv = true,
            season = 1,
            episode = 1
        )

        assertTrue(streams.any { it.qualityBadge == "4K" && it.url.contains("Dark.S01E01.2160p.mkv") })
        assertTrue(streams.any { it.qualityBadge == "1080p" && it.url.contains("Dark.S01E01.1080p.mkv") })
    }

    @Test
    fun hdHub4uCollectsUncovered4kHubDriveAlongsideHubCloudInHblinks() = runBlocking {
        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                when (req.url.toString()) {
                    "https://hblinks.lol/archives/119795" -> htmlResponse(
                        req,
                        """
                        <html><body>
                          <h3>720p – <a href="https://hubcloud.mov/drive/kapil720">Direct</a></h3>
                          <h3>1080p – <a href="https://hubcloud.mov/drive/kapil1080">Direct</a></h3>
                          <h3>4K SDR WEB-DL [5.9GB] – <a href="https://hubdrive.blog/file/6741768836">Drive</a></h3>
                        </body></html>
                        """.trimIndent()
                    )

                    "https://hubdrive.blog/file/6741768836" -> htmlResponse(
                        req,
                        """
                        <html><body>
                          <a class="sidebar-brand" href="https://hubdrive.blog">HubDrive</a>
                          <h5><a class="btn btn-primary btn-user btn-success1" href="https://hubcloud.mov/drive/zgyzosvtzbwwzl2">[HubCloud Server]</a></h5>
                        </body></html>
                        """.trimIndent()
                    )

                    else -> htmlResponse(req, "Unexpected: ${req.url}", code = 404)
                }
            }
            .build()

        HdHub4uProvider.httpClientOverrideForTest = mockClient
        ProviderCloudSupport.cloudResolverOverrideForTest = { candidate, _, _ ->
            when {
                candidate.downloadUrl.contains("zgyzosvtzbwwzl2") -> listOf(
                    ProviderCloudSupport.buildDirectStream(
                        url = "https://1e944b5039411ad4aa3552df9a08743d.r2.cloudflarestorage.com/hub/Kapil.S05E01.4K.mkv",
                        serverName = "CF Storage",
                        title = "Kapil S05E01 4K",
                        qualityBadge = "4K",
                        providerId = "hdhub4u",
                        providerName = "HDHub4u"
                    )
                )
                candidate.downloadUrl.contains("kapil1080") -> listOf(
                    ProviderCloudSupport.buildDirectStream(
                        url = "https://1c8e2ebb17c55ccc855414dc97ed1e80.r2.cloudflarestorage.com/hub/Kapil.S05E01.1080p.mkv",
                        serverName = "CF Storage",
                        title = "Kapil S05E01 1080p",
                        qualityBadge = "1080p",
                        providerId = "hdhub4u",
                        providerName = "HDHub4u"
                    )
                )
                else -> emptyList()
            }
        }

        val streams = HdHub4uProvider.resolveLinkToStreams(
            rawLink = "https://hblinks.lol/archives/119795",
            postTitle = "The Great Indian Kapil Show S05",
            qualityBadge = "HD",
            postUrl = "https://hdhub.mock/kapil/",
            isTv = false,
            episode = 1,
            season = 5
        )

        assertTrue(streams.any { it.qualityBadge == "4K" && it.url.contains("Kapil.S05E01.4K.mkv") })
        assertTrue(streams.any { it.qualityBadge == "1080p" && it.url.contains("Kapil.S05E01.1080p.mkv") })
    }

    @Test
    fun hdHub4uResolvesSearchRecoverApiAndDeprioritizesThrottledFslR2() = runBlocking {
        val mockQueryB64 = Base64.getEncoder().encodeToString("The Royals S01 Episode 1 1080p".toByteArray(StandardCharsets.UTF_8))
        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                when {
                    url.startsWith("https://hubcloud.mov/drive/search-recover.php") && url.contains("api=search") ->
                        jsonResponse(
                            req,
                            """{"hits":[{"file_name":"The.Royals.S01E01.1080p.mkv","url":"https://hubcloud.mov/drive/royals1080e1"}]}"""
                        )

                    else -> htmlResponse(req, "Not found", code = 404)
                }
            }
            .build()

        HdHub4uProvider.httpClientOverrideForTest = mockClient
        val resolvedTarget = HdHub4uProvider.resolveHubCloudSearchRecover(
            "https://hubcloud.mov/drive/search-recover.php?from_ac=tok&q=$mockQueryB64",
            targetEpisode = 1
        )
        assertEquals("https://hubcloud.mov/drive/royals1080e1", resolvedTarget)

        val slowFsl = ProviderCloudSupport.buildDirectStream(
            url = "https://ea440757db08188919db6927408e5661.r2.cloudflarestorage.com/hub/file1080.mkv",
            serverName = "CF Storage",
            title = "Maatrubhumi 1080p -HDHub4u.Ms",
            qualityBadge = "1080p",
            providerId = "hdhub4u",
            providerName = "HDHub4u"
        )
        val fastFslv2 = ProviderCloudSupport.buildDirectStream(
            url = "https://701ab416771ea1b49a24683d35a33206.r2.cloudflarestorage.com/hub/file1080.mkv",
            serverName = "CF Storage",
            title = "Maatrubhumi 1080p -HDHub4u.Ms",
            qualityBadge = "1080p",
            providerId = "hdhub4u",
            providerName = "HDHub4u"
        )
        val gdrive = ProviderCloudSupport.buildDirectStream(
            url = "https://video-downloads.googleusercontent.com/abc",
            serverName = "GDrive (download only)",
            title = "Maatrubhumi 1080p -HDHub4u.Ms",
            qualityBadge = "1080p",
            providerId = "hdhub4u",
            providerName = "HDHub4u"
        )

        val cleaned = ProviderCloudSupport.sanitizeCloudStreams(
            raw = listOf(gdrive, slowFsl, fastFslv2),
            providerId = "hdhub4u",
            providerName = "HDHub4u",
            verifyPixeldrain = false
        )

        assertEquals(3, cleaned.size)
        assertEquals("CF Storage", cleaned[0].serverName)
        assertEquals(fastFslv2.url, cleaned[0].url)
        assertEquals("CF Mirror", cleaned[1].serverName)
        assertEquals("GDrive (download only)", cleaned[2].serverName)
    }

    @Test
    fun googleUserContentFastDlAndInstantDownloadScoreBelowRangeCapableMirrors() {
        val instantDownload = ProviderCloudSupport.buildDirectStream(
            url = "https://video-downloads.googleusercontent.com/xyz123",
            serverName = "Instant Download",
            title = "The Royals S01E01 1080p",
            qualityBadge = "1080p",
            providerId = "moviesmod",
            providerName = "MoviesMod"
        )
        val fastDlGoogle = ProviderCloudSupport.buildDirectStream(
            url = "https://video-downloads.googleusercontent.com/uvw789",
            serverName = "FastDl",
            title = "The Devil's Hour S03E01 1080p",
            qualityBadge = "1080p",
            providerId = "vegamovies",
            providerName = "VegaMovies"
        )
        val pixeldrain = ProviderCloudSupport.buildDirectStream(
            url = "https://pixeldrain.dev/api/file/abc123?download",
            serverName = "Pixeldrain",
            title = "The Royals S01E01 1080p",
            qualityBadge = "1080p",
            providerId = "hdhub4u",
            providerName = "HDHub4u"
        )

        assertTrue(ProviderCloudSupport.isLowReliabilityOrNoRangeStream(instantDownload.serverName, instantDownload.url))
        assertTrue(ProviderCloudSupport.isLowReliabilityOrNoRangeStream(fastDlGoogle.serverName, fastDlGoogle.url))
        assertFalse(ProviderCloudSupport.isLowReliabilityOrNoRangeStream(pixeldrain.serverName, pixeldrain.url))

        assertTrue(
            ProviderCloudSupport.streamReliabilityScore(pixeldrain) >
                ProviderCloudSupport.streamReliabilityScore(fastDlGoogle)
        )
        assertTrue(
            ProviderCloudSupport.streamReliabilityScore(pixeldrain) >
                ProviderCloudSupport.streamReliabilityScore(instantDownload)
        )
        assertEquals(150, ProviderCloudSupport.streamReliabilityScore(fastDlGoogle))
        assertEquals(150, ProviderCloudSupport.streamReliabilityScore(instantDownload))
        assertEquals(10, MultiProviderResolver.serverPriorityScore(instantDownload))
    }

    @Test
    fun cfWorkerRanksBelowReliableMirrorsAndFailsProbeOnSecondChunk403() = runBlocking {
        val cfWorker = ProviderCloudSupport.buildDirectStream(
            url = "https://purple-fire-deb1.maxifi91007948.workers.dev/abc::def/123/movie.mkv",
            serverName = "CF Worker",
            title = "Apocalypse Z 4K",
            qualityBadge = "4K",
            providerId = "hdhub4u",
            providerName = "HDHub4u"
        )
        val pixeldrain = ProviderCloudSupport.buildDirectStream(
            url = "https://pixeldrain.dev/api/file/abc123?download",
            serverName = "Pixeldrain",
            title = "Apocalypse Z 4K",
            qualityBadge = "4K",
            providerId = "hdhub4u",
            providerName = "HDHub4u"
        )
        val cfStorage = ProviderCloudSupport.buildDirectStream(
            url = "https://t3.r2.cloudflarestorage.com/hub/movie.mkv",
            serverName = "CF Storage",
            title = "Apocalypse Z 4K",
            qualityBadge = "4K",
            providerId = "hdhub4u",
            providerName = "HDHub4u"
        )

        assertTrue(ProviderCloudSupport.isLowReliabilityOrNoRangeStream(cfWorker.serverName, cfWorker.url))
        assertTrue(ProviderCloudSupport.streamReliabilityScore(pixeldrain) > ProviderCloudSupport.streamReliabilityScore(cfWorker))
        assertTrue(MultiProviderResolver.serverPriorityScore(pixeldrain) < MultiProviderResolver.serverPriorityScore(cfWorker))

        val sorted = MultiProviderResolver.sortStreams(listOf(cfWorker, pixeldrain, cfStorage))
        assertEquals("CF Storage", sorted[0].serverName)
        assertEquals("Pixeldrain", sorted[1].serverName)
        assertEquals("CF Worker", sorted[2].serverName)

        // Probe 1 (bytes=0-65535) returns 206, Probe 2 (bytes=65536-131071) returns 403 JSON quota exceeded
        val fakeArbiterClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val range = req.header("Range").orEmpty()
                if (range == "bytes=0-65535") {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(206)
                        .message("Partial Content")
                        .addHeader("Content-Type", "video/x-matroska")
                        .addHeader("Content-Range", "bytes 0-65535/1000000")
                        .body(ByteArray(1024).toResponseBody("video/x-matroska".toMediaType()))
                        .build()
                } else {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(403)
                        .message("Forbidden")
                        .addHeader("Content-Type", "text/html;charset=UTF-8")
                        .body("""{"error":{"code":403,"reason":"downloadQuotaExceeded"}}""".toResponseBody("text/html".toMediaType()))
                        .build()
                }
            }
            .build()

        val probe = com.oam.zenithmovies.streaming.engine.StreamFastArbiter.probeStream(cfWorker, fakeArbiterClient)
        assertFalse(probe.isHealthy)
        assertTrue(probe.failureReason.orEmpty().contains("403"))
    }

    @Test
    fun multiProviderResolverCoalescesConcurrentCallsForSameTitle() = runBlocking {
        val extractorCalls = AtomicInteger(0)
        MultiProviderResolver.metadataResolverOverrideForTest = { tmdbId, title, isTv, season, episode ->
            MultiProviderResolver.ResolvedMediaMeta(
                tmdbId = tmdbId,
                imdbId = "tt4154796",
                title = title,
                year = "2019",
                releaseDate = "2019-04-24",
                isTv = isTv,
                season = season,
                episode = episode
            )
        }
        MultiProviderResolver.primaryExtractorOverrideForTest = { _, _, _, _, _, _, onStreamFound ->
            extractorCalls.incrementAndGet()
            val first = ProviderCloudSupport.buildDirectStream(
                url = "https://pixeldrain.dev/api/file/coalesce1",
                serverName = "Pixeldrain",
                title = "Avengers Endgame",
                qualityBadge = "1080p",
                providerId = "vegamovies",
                providerName = "VegaMovies"
            )
            delay(120)
            onStreamFound(first)
            delay(250)
            listOf(first)
        }

        val caller1First = mutableListOf<String>()
        val caller2First = mutableListOf<String>()
        val caller2Updated = mutableListOf<Int>()

        val job1 = async {
            MultiProviderResolver.resolveAllStreams(
                tmdbId = 29953401,
                initialTitle = "Avengers: Endgame",
                isTv = false,
                season = 1,
                episode = 1,
                onFirstStream = { caller1First.add(it.serverName) },
                onStreamsUpdated = {}
            )
        }
        delay(180) // Join after first stream emitted, before primary extractor finishes
        val job2 = async {
            MultiProviderResolver.resolveAllStreams(
                tmdbId = 29953401,
                initialTitle = "Avengers: Endgame",
                isTv = false,
                season = 1,
                episode = 1,
                onFirstStream = { caller2First.add(it.serverName) },
                onStreamsUpdated = { caller2Updated.add(it.size) }
            )
        }

        val (res1, res2) = listOf(job1, job2).awaitAll()
        assertEquals(1, extractorCalls.get())
        assertEquals(listOf("Pixeldrain"), caller1First)
        assertEquals(listOf("Pixeldrain"), caller2First)
        assertTrue(caller2Updated.any { it >= 1 })
        assertEquals(1, res1.size)
        assertEquals(1, res2.size)
    }

    @Test
    fun multiProviderResolverHedgesSecondaryWhenPrimaryIsSlow() = runBlocking {
        MultiProviderResolver.metadataResolverOverrideForTest = { tmdbId, title, isTv, season, episode ->
            MultiProviderResolver.ResolvedMediaMeta(
                tmdbId = tmdbId,
                imdbId = "tt9990001",
                title = title,
                year = "2026",
                releaseDate = "2026-01-01",
                isTv = isTv,
                season = season,
                episode = episode
            )
        }
        val firstAtMs = AtomicInteger(0)
        val startMs = System.currentTimeMillis()
        MultiProviderResolver.primaryExtractorOverrideForTest = { _, _, _, _, _, _, _ ->
            delay(3_600)
            emptyList()
        }
        MultiProviderResolver.hdHubExtractorOverrideForTest = { _, _, _, _, _, _, onStreamFound ->
            val hedged = ProviderCloudSupport.buildDirectStream(
                url = "https://hdhub-hedge.mock/stream.mkv",
                serverName = "CF Storage",
                title = "Slow Primary Movie",
                qualityBadge = "1080p",
                providerId = "hdhub4u",
                providerName = "HDHub4u"
            )
            onStreamFound(hedged)
            listOf(hedged)
        }
        MultiProviderResolver.moviesModExtractorOverrideForTest = { _, _, _, _, _, _, _ -> emptyList() }

        var firstServer: String? = null
        val results = MultiProviderResolver.resolveAllStreams(
            tmdbId = 9990001,
            initialTitle = "Slow Primary Movie",
            isTv = false,
            season = 1,
            episode = 1,
            onFirstStream = {
                firstServer = it.serverName
                firstAtMs.set((System.currentTimeMillis() - startMs).toInt())
            },
            onStreamsUpdated = {}
        )
        assertEquals("CF Storage", firstServer)
        assertTrue("Expected hedged stream before primary 3600ms timeout, took ${firstAtMs.get()}ms", firstAtMs.get() < 3_400)
        assertEquals(1, results.size)
    }

    @Test
    fun vegadriveExtractorEmitsFastProviderBeforeSlowProviderFinishes() = runBlocking {
        val incrementalTimes = mutableListOf<Pair<String, Long>>()
        val startMs = System.currentTimeMillis()
        val client = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                when {
                    url == "https://one.vegadrive.mock/s/abc123" -> {
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body("<html></html>".toResponseBody("text/html".toMediaType()))
                            .build()
                    }
                    url == "https://one.vegadrive.mock/d/abc123/pixeldrain" -> {
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(302)
                            .message("Found")
                            .addHeader("Location", "https://pixeldrain.dev/u/fast999")
                            .body(ByteArray(0).toResponseBody(null))
                            .build()
                    }
                    url.contains("/d/abc123/transferit") -> {
                        Thread.sleep(900)
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(404)
                            .message("Not Found")
                            .body(ByteArray(0).toResponseBody(null))
                            .build()
                    }
                    else -> {
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(404)
                            .message("Not Found")
                            .body(ByteArray(0).toResponseBody(null))
                            .build()
                    }
                }
            }
            .build()

        val all = VegadriveExtractor.extract(
            vegadriveUrl = "https://one.vegadrive.mock/s/abc123",
            candidate = VegaMoviesProvider.VegaReleaseCandidate("Test (2026) 1080p", "https://one.vegadrive.mock/s/abc123", "1080p", "Hindi", ""),
            audioBadge = "Hindi",
            detectedLangs = listOf("hi"),
            isMulti = false,
            userAgent = "TestUA",
            clientOverride = client,
            onStreamFound = { stream ->
                synchronized(incrementalTimes) {
                    incrementalTimes.add(stream.serverName to (System.currentTimeMillis() - startMs))
                }
            }
        )
        assertEquals(1, all.size)
        assertEquals(1, incrementalTimes.size)
        assertEquals("Pixeldrain", incrementalTimes.first().first)
        assertTrue(
            "Expected Pixeldrain callback before slow sibling 900ms sleep finished (got ${incrementalTimes.first().second}ms)",
            incrementalTimes.first().second < 750L
        )
    }

    @Test
    fun providerCloudSupportRegistrySingleFlightsAndCachesAllProviders() {
        ProviderCloudSupport.resetForTest()
        val fetchCount = AtomicInteger(0)
        val registryJson = """
            {
              "Vega": {"url": "https://vegamoviez.cv/"},
              "drive": {"url": "https://new6.moviesdrive.cyou"},
              "hdhub": {"url": "https://new18.hdhub4u.cl"},
              "Moviesmod": {"url": "https://moviesmod.free"}
            }
        """.trimIndent()
        val fakeClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                fetchCount.incrementAndGet()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(registryJson.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        ProviderCloudSupport.ensureDynamicRegistryLoaded(force = false, client = fakeClient)
        assertEquals("https://vegamoviez.cv", ProviderCloudSupport.getDynamicUrl("Vega", "https://fallback", fakeClient))
        assertEquals("https://new6.moviesdrive.cyou", ProviderCloudSupport.getDynamicUrl("drive", "https://fallback", fakeClient))
        assertEquals("https://new18.hdhub4u.cl", ProviderCloudSupport.getDynamicUrl("hdhub", "https://fallback", fakeClient))
        assertEquals("https://moviesmod.free", ProviderCloudSupport.getDynamicUrl("Moviesmod", "https://fallback", fakeClient))
        assertEquals(1, fetchCount.get())
    }
}
