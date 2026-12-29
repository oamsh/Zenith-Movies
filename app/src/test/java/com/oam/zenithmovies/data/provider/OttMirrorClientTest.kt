package com.oam.zenithmovies.data.provider

import com.oam.zenithmovies.data.repository.CatalogProviderInfo
import com.oam.zenithmovies.data.repository.CatalogProviderManager
import com.oam.zenithmovies.data.repository.StreamingSourceMode
import com.oam.zenithmovies.streaming.model.StreamMediaType
import com.oam.zenithmovies.streaming.player.NativePlayerEngine
import com.oam.zenithmovies.ui.screens.player.resolvePlayerQualityPill
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class OttMirrorClientTest {

    @After
    fun tearDown() {
        OttMirrorClient.resetForTest()
        OttMirrorStreamResolver.resetForTest()
        CatalogProviderManager.resetForTest()
        StreamCacheManager.clear()
        MultiProviderResolver.streamingSourceModeOverrideForTest = null
        MultiProviderResolver.autoFallbackToOttOverrideForTest = null
        MultiProviderResolver.enabledProviderOrderOverrideForTest = null
        MultiProviderResolver.metadataResolverOverrideForTest = null
        MultiProviderResolver.clearAllEmbedProbeStateForTest()
    }

    @Test
    fun `ensureSessionToken completes delayed verify2 handshake and coalesces concurrent callers`() = runBlocking {
        OttMirrorClient.baseUrlOverrideForTest = "https://net89.cc"
        OttMirrorClient.handshakePollIntervalMsForTest = 10L
        OttMirrorClient.handshakeMaxWaitMsForTest = 2_000L

        val homeHits = AtomicInteger(0)
        val userverHits = AtomicInteger(0)
        val verifyPolls = AtomicInteger(0)

        OttMirrorClient.transportOverrideForTest = object : OttMirrorClient.HttpTransport {
            override suspend fun execute(request: OttMirrorClient.HttpRequestSpec): OttMirrorClient.HttpResponseSpec {
                return when {
                    request.url.contains("/mobile/home") && homeHits.incrementAndGet() == 1 -> {
                        OttMirrorClient.HttpResponseSpec(
                            statusCode = 200,
                            url = request.url,
                            headers = mapOf("Set-Cookie" to listOf("addhash=abc123; path=/")),
                            body = """
                                <body data-addhash="abc123::xyz::1797495000::ni">
                                <script>
                                  var Vsite2 = "userver";
                                  var Qury = "ffr455";
                                  var Msite = "https://" + Vsite2 + ".net89.cc/";
                                  window.open(Msite + '?' + Qury + '=' + addhash2 + "&a=y&t=" + Math.random(), '_blank');
                                  $.ajax({type:"POST", url:"/mobile/verify2.php", data:{verify:addhash}});
                                </script>
                                </body>
                            """.trimIndent()
                        )
                    }
                    request.url.startsWith("https://userver.net89.cc/") -> {
                        userverHits.incrementAndGet()
                        OttMirrorClient.HttpResponseSpec(301, request.url, emptyMap(), "")
                    }
                    request.url.endsWith("/mobile/verify2.php") -> {
                        val n = verifyPolls.incrementAndGet()
                        // Simulate >5 polls of "Waiting for your ads click." before "All Done"
                        if (n < 8) {
                            OttMirrorClient.HttpResponseSpec(
                                200,
                                request.url,
                                emptyMap(),
                                """{"c":"y","statusup":"Waiting for your ads click."}"""
                            )
                        } else {
                            OttMirrorClient.HttpResponseSpec(
                                200,
                                request.url,
                                emptyMap(),
                                """{"c":"y","statusup":"All Done"}"""
                            )
                        }
                    }
                    request.url.contains("/mobile/home") -> {
                        OttMirrorClient.HttpResponseSpec(
                            statusCode = 200,
                            url = request.url,
                            headers = mapOf("Set-Cookie" to listOf("t_hash_t=tok111%3A%3Ah222%3A%3A1799999999%3A%3Ani%3A%3Am; path=/")),
                            body = "<html>Home</html>"
                        )
                    }
                    else -> OttMirrorClient.HttpResponseSpec(404, request.url, emptyMap(), "")
                }
            }
        }

        val tokens = listOf(
            async { OttMirrorClient.ensureSessionToken() },
            async { OttMirrorClient.ensureSessionToken() },
            async { OttMirrorClient.ensureSessionToken() }
        ).awaitAll()

        assertTrue(tokens.all { it == "tok111::h222::1799999999::ni::m" })
        assertEquals(1, userverHits.get())
        assertEquals(8, verifyPolls.get())
    }

    @Test
    fun `Panchayat S5E1 resolves via pv search, pv post, paginated pv episodes, and pv playlist end-to-end`() = runBlocking {
        OttMirrorClient.seedSessionForTest("https://net89.cc", "tok111::h222::1799999999::ni::m")
        OttMirrorClient.baseUrlOverrideForTest = "https://net89.cc"

        val requestedPaths = CopyOnWriteArrayList<Pair<String, String>>()

        OttMirrorClient.transportOverrideForTest = object : OttMirrorClient.HttpTransport {
            override suspend fun execute(request: OttMirrorClient.HttpRequestSpec): OttMirrorClient.HttpResponseSpec {
                val cookie = request.headers["Cookie"].orEmpty()
                requestedPaths.add(request.url to cookie)
                assertTrue("Expected ext_name cookie in $cookie", cookie.contains("ext_name=ojplmecpdpgccookcobabopnaifgidhf"))

                return when {
                    // Prime search MUST hit /mobile/pv/search.php (not /mobile/search.php)
                    request.url.contains("/mobile/pv/search.php") -> {
                        assertTrue(cookie.contains("ott=pv"))
                        OttMirrorClient.HttpResponseSpec(
                            200,
                            request.url,
                            emptyMap(),
                            """{"searchResult":[{"id":"0KEP4A6DWRKFYQFTSU5RXHEAN2","t":"Panchayat","y":"2020","r":"Series"}]}"""
                        )
                    }
                    // Netflix & Disney return default "Top Searches" / no result
                    request.url.contains("/mobile/search.php") -> {
                        OttMirrorClient.HttpResponseSpec(
                            200,
                            request.url,
                            emptyMap(),
                            """{"status":"n","type":1,"head":"Top Searches","searchResult":[{"id":"81446288","t":"From"}]}"""
                        )
                    }
                    request.url.contains("/mobile/hs/search.php") -> {
                        assertTrue(cookie.contains("ott=dp"))
                        OttMirrorClient.HttpResponseSpec(200, request.url, emptyMap(), """{"status":"y","searchResult":[]}""")
                    }
                    request.url.contains("/mobile/pv/post.php") -> {
                        OttMirrorClient.HttpResponseSpec(
                            200,
                            request.url,
                            emptyMap(),
                            """
                            {
                              "status":"y",
                              "title":"Panchayat",
                              "year":"2020",
                              "genre":"Comedy, Drama",
                              "season":[
                                {"s":"1","id":"S1_ID"},
                                {"s":"5","id":"0T5V7A8BMUUO5ZZG1DT4BL70BR"}
                              ]
                            }
                            """.trimIndent()
                        )
                    }
                    request.url.contains("/mobile/pv/episodes.php") -> {
                        OttMirrorClient.HttpResponseSpec(
                            200,
                            request.url,
                            emptyMap(),
                            """
                            {
                              "episodes":[
                                {"id":"0U4S9QZEXFKYEGDQZ591NZU2RC","t":"Ghaayal Sher","s":"S5","ep":"E1","time":"36m"}
                              ],
                              "nextPageShow":0
                            }
                            """.trimIndent()
                        )
                    }
                    request.url.contains("/mobile/pv/playlist.php") -> {
                        OttMirrorClient.HttpResponseSpec(
                            200,
                            request.url,
                            emptyMap(),
                            """
                            [{
                              "sources":[
                                {"file":"/mobile/pv/hls/0U4S9QZEXFKYEGDQZ591NZU2RC.m3u8?in=abc&hd=off","label":"Auto","type":"application/vnd.apple.mpegurl"},
                                {"file":"/mobile/pv/hls/0U4S9QZEXFKYEGDQZ591NZU2RC.m3u8?q=720p&in=abc","label":"Mid HD","type":"application/vnd.apple.mpegurl"}
                              ],
                              "tracks":[
                                {"kind":"captions","file":"//pv.subscdn.top/subs/panchayat_s5e1.vtt","label":"English"}
                              ]
                            }]
                            """.trimIndent()
                        )
                    }
                    request.url.contains("/mobile/pv/hls/") -> {
                        OttMirrorClient.HttpResponseSpec(200, request.url, emptyMap(), "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=2000000\nchunk.m3u8")
                    }
                    else -> OttMirrorClient.HttpResponseSpec(404, request.url, emptyMap(), "")
                }
            }
        }

        MultiProviderResolver.streamingSourceModeOverrideForTest = StreamingSourceMode.OTT_MIRRORS
        val streams = MultiProviderResolver.resolveAllStreams(
            tmdbId = 101352,
            initialTitle = "Panchayat",
            isTv = true,
            season = 5,
            episode = 1,
            imdbId = "tt12004706",
            releaseYear = "2020",
            onFirstStream = {},
            onStreamsUpdated = {}
        )

        assertTrue(requestedPaths.any { it.first.contains("/mobile/pv/search.php?s=Panchayat") })
        assertTrue(requestedPaths.any { it.first.contains("/mobile/hs/search.php?s=Panchayat") })
        assertEquals(2, streams.size)
        val top = streams.first()
        assertEquals("primeMirror", top.providerId)
        assertEquals("Prime Mirror", top.providerName)
        assertEquals(StreamMediaType.HLS, top.mediaType)
        assertTrue(top.url.startsWith("https://net89.cc/mobile/pv/hls/"))
        assertTrue(top.headers["Cookie"].orEmpty().contains("ott=pv"))
        assertTrue(top.headers["Cookie"].orEmpty().contains("ext_name=ojplmecpdpgccookcobabopnaifgidhf"))
        assertEquals(1, top.subtitles.size)
        assertEquals("https://pv.subscdn.top/subs/panchayat_s5e1.vtt", top.subtitles.first().url)
    }

    @Test
    fun `getEpisodes fetches paginated pages until target episode is found`() = runBlocking {
        OttMirrorClient.seedSessionForTest("https://net89.cc", "tok111::h222::1799999999::ni::m")
        OttMirrorClient.baseUrlOverrideForTest = "https://net89.cc"

        OttMirrorClient.transportOverrideForTest = object : OttMirrorClient.HttpTransport {
            override suspend fun execute(request: OttMirrorClient.HttpRequestSpec): OttMirrorClient.HttpResponseSpec {
                return when {
                    request.url.contains("page=1") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        """{"episodes":[{"id":"ep1","t":"One","ep":"E1"}],"nextPageShow":1}"""
                    )
                    request.url.contains("page=2") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        """{"episodes":[{"id":"ep12","t":"Twelve","ep":"E12"}],"nextPageShow":0}"""
                    )
                    else -> OttMirrorClient.HttpResponseSpec(404, request.url, emptyMap(), "")
                }
            }
        }

        val episodes = OttMirrorClient.getEpisodes(
            provider = OttMirrorClient.OttProvider.PRIME,
            episodesLink = "season1|show1|pv|TestShow|1",
            targetEpisode = 12
        )

        val matched = OttMirrorStreamResolver.selectEpisode(episodes, targetSeason = 1, targetEpisode = 12)
        assertNotNull(matched)
        assertEquals("ep12", matched!!.id)
    }

    @Test
    fun `Netflix movie with episodes null array resolves cleanly as movie stream`() = runBlocking {
        OttMirrorClient.seedSessionForTest("https://net89.cc", "tok111::h222::1799999999::ni::m")
        OttMirrorClient.baseUrlOverrideForTest = "https://net89.cc"

        OttMirrorClient.transportOverrideForTest = object : OttMirrorClient.HttpTransport {
            override suspend fun execute(request: OttMirrorClient.HttpRequestSpec): OttMirrorClient.HttpResponseSpec {
                return when {
                    request.url.contains("/mobile/search.php") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        """{"status":"y","searchResult":[{"id":83074116,"t":"Drishyam: The Conclusion"}]}"""
                    )
                    request.url.contains("/mobile/pv/search.php") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        """{"searchResult":[]}"""
                    )
                    request.url.contains("/mobile/hs/search.php") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        """{"searchResult":[]}"""
                    )
                    request.url.contains("/mobile/post.php?id=83074116") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        """{"status":"y","title":"Drishyam: The Conclusion","year":"2026","type":"m","episodes":[null]}"""
                    )
                    request.url.contains("/mobile/playlist.php?id=83074116") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        """[{"sources":[{"file":"/mobile/hls/83074116.m3u8?in=valid123::ni::m","label":"Mid HD","type":"application/vnd.apple.mpegurl"}]}]"""
                    )
                    request.url.contains("/mobile/hls/83074116.m3u8") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        "#EXTM3U\nchunk.m3u8"
                    )
                    else -> OttMirrorClient.HttpResponseSpec(404, request.url, emptyMap(), "")
                }
            }
        }

        MultiProviderResolver.streamingSourceModeOverrideForTest = StreamingSourceMode.OTT_MIRRORS
        val streams = MultiProviderResolver.resolveAllStreams(
            tmdbId = 123456,
            initialTitle = "Drishyam: The Conclusion",
            isTv = false,
            season = 1,
            episode = 1,
            imdbId = "tt9999999",
            releaseYear = "2026",
            onFirstStream = {},
            onStreamsUpdated = {}
        )

        assertEquals(1, streams.size)
        assertEquals("netflixMirror", streams.first().providerId)
        assertEquals("720p", streams.first().qualityBadge)
        assertTrue(streams.first().url.startsWith("https://net89.cc/mobile/hls/83074116.m3u8"))
    }

    @Test
    fun `edition tags match clean movie title while rejecting wrong sequels and retrying subtitle prefix query`() = runBlocking {
        val candidates = listOf(
            com.oam.zenithmovies.data.provider.vega.VegaPost(
                title = "Dhurandhar The Revenge (Raw & Undekha) (Uncensored)",
                link = "seq1",
                imageUrl = "",
                providerId = "netflixMirror"
            ),
            com.oam.zenithmovies.data.provider.vega.VegaPost(
                title = "Dhurandhar (Raw & Undekha)",
                link = "main1",
                imageUrl = "",
                providerId = "netflixMirror",
                tag = "2025"
            )
        )
        val matched = OttMirrorStreamResolver.selectMatchingPosts(
            posts = candidates,
            expectedTitle = "Dhurandhar",
            expectedYear = "2025",
            isTv = false
        )
        assertEquals(listOf("main1"), matched.map { it.link })

        val queries = OttMirrorStreamResolver.buildSearchQueries("Drishyam: The Conclusion")
        assertTrue(queries.contains("Drishyam The Conclusion"))
        assertTrue(queries.contains("Drishyam"))
    }

    @Test
    fun `getStreams refreshes token when playlist returns in=unknown marker`() = runBlocking {
        OttMirrorClient.seedSessionForTest("https://net89.cc", "oldtok::h1::1799999999::ni::m")
        OttMirrorClient.baseUrlOverrideForTest = "https://net89.cc"
        OttMirrorClient.handshakePollIntervalMsForTest = 5L
        OttMirrorClient.handshakeMaxWaitMsForTest = 500L

        val playlistCalls = AtomicInteger(0)
        OttMirrorClient.transportOverrideForTest = object : OttMirrorClient.HttpTransport {
            override suspend fun execute(request: OttMirrorClient.HttpRequestSpec): OttMirrorClient.HttpResponseSpec {
                return when {
                    request.url.contains("/mobile/playlist.php") -> {
                        val call = playlistCalls.incrementAndGet()
                        val tokenArg = if (call == 1) "unknown::ni" else "fresh123::ni::m"
                        OttMirrorClient.HttpResponseSpec(
                            200,
                            request.url,
                            emptyMap(),
                            """[{"sources":[{"file":"/mobile/hls/99.m3u8?in=$tokenArg","label":"Mid HD"}]}]"""
                        )
                    }
                    request.url.contains("/mobile/home") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        mapOf("Set-Cookie" to listOf("t_hash_t=newtok%3A%3Ah2%3A%3A1799999999%3A%3Ani%3A%3Am; path=/")),
                        "<html>ok</html>"
                    )
                    request.url.contains("/mobile/hls/99.m3u8") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        "#EXTM3U"
                    )
                    else -> OttMirrorClient.HttpResponseSpec(404, request.url, emptyMap(), "")
                }
            }
        }

        val streams = OttMirrorClient.getStreams(
            provider = OttMirrorClient.OttProvider.NETFLIX,
            link = "99||Movie",
            fallbackTitle = "Movie"
        )
        assertEquals(2, playlistCalls.get())
        assertEquals(1, streams.size)
        assertTrue(streams.first().url.contains("in=fresh123::ni::m"))
    }

    @Test
    fun `TitleMatcher preserves stop-word numeric and accented titles without matching spin-offs`() {
        assertEquals(listOf("from"), TitleMatcher.cleanTitleTokens("From"))
        assertEquals(listOf("scratch"), TitleMatcher.cleanTitleTokens("From Scratch"))
        assertTrue(TitleMatcher.isTitleMatch("From", "From", isTv = true))
        org.junit.Assert.assertFalse(TitleMatcher.isTitleMatch("From", "From Scratch", isTv = true))

        assertEquals(listOf("1917"), TitleMatcher.cleanTitleTokens("1917"))
        assertTrue(TitleMatcher.isTitleMatch("1917", "1917", isTv = false))

        assertTrue(TitleMatcher.isTitleMatch("Shōgun", "Shogun", isTv = true))

        // Multi-season series year drift allowed for TV, strict for movies
        assertTrue(TitleMatcher.isYearConsistent("2016", "2025", isTv = true))
        org.junit.Assert.assertFalse(TitleMatcher.isYearConsistent("2016", "2025", isTv = false))
    }

    @Test
    fun `From series resolves S3E1 cleanly via Netflix Mirror despite stop-word title`() = runBlocking {
        OttMirrorClient.seedSessionForTest("https://net89.cc", "tok111::h222::1799999999::ni::m")
        OttMirrorClient.baseUrlOverrideForTest = "https://net89.cc"

        OttMirrorClient.transportOverrideForTest = object : OttMirrorClient.HttpTransport {
            override suspend fun execute(request: OttMirrorClient.HttpRequestSpec): OttMirrorClient.HttpResponseSpec {
                return when {
                    request.url.contains("/mobile/search.php") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        """{"status":"y","searchResult":[{"id":"81446288","t":"From"},{"id":81104486,"t":"From Scratch"}]}"""
                    )
                    request.url.contains("/mobile/pv/search.php") || request.url.contains("/mobile/hs/search.php") ->
                        OttMirrorClient.HttpResponseSpec(200, request.url, emptyMap(), """{"searchResult":[]}""")
                    request.url.contains("/mobile/post.php?id=81446288") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        """{"status":"y","title":"From","year":"2022","type":"t","season":[{"s":"1","id":"81446289"},{"s":"3","id":"81993530"}]}"""
                    )
                    request.url.contains("/mobile/episodes.php") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        """{"episodes":[{"id":"81993531","t":"Shatter","s":"S3","ep":"E1"}],"nextPageShow":0}"""
                    )
                    request.url.contains("/mobile/playlist.php?id=81993531") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        """[{"sources":[{"file":"/mobile/hls/81993531.m3u8?in=valid123::ni::m&hd=off","label":"Auto"}]}]"""
                    )
                    request.url.contains("/mobile/hls/81993531.m3u8") ->
                        OttMirrorClient.HttpResponseSpec(200, request.url, emptyMap(), "#EXTM3U")
                    else -> OttMirrorClient.HttpResponseSpec(404, request.url, emptyMap(), "")
                }
            }
        }

        MultiProviderResolver.streamingSourceModeOverrideForTest = StreamingSourceMode.OTT_MIRRORS
        val streams = MultiProviderResolver.resolveAllStreams(
            tmdbId = 124364,
            initialTitle = "From",
            isTv = true,
            season = 3,
            episode = 1,
            imdbId = "tt9813792",
            releaseYear = "2022",
            onFirstStream = {},
            onStreamsUpdated = {}
        )

        assertEquals(1, streams.size)
        assertEquals("netflixMirror", streams.first().providerId)
        assertEquals("Auto", streams.first().qualityBadge)
    }

    @Test
    fun `getMeta caches inline episodes fallback when season list is absent`() = runBlocking {
        OttMirrorClient.seedSessionForTest("https://net89.cc", "tok111::h222::1799999999::ni::m")
        OttMirrorClient.baseUrlOverrideForTest = "https://net89.cc"

        OttMirrorClient.transportOverrideForTest = object : OttMirrorClient.HttpTransport {
            override suspend fun execute(request: OttMirrorClient.HttpRequestSpec): OttMirrorClient.HttpResponseSpec {
                return when {
                    request.url.contains("/mobile/post.php?id=mini1") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        """{"status":"y","title":"Mini Show","year":"2025","type":"t","episodes":[{"id":"ep101","t":"Pilot","ep":"E1"}]}"""
                    )
                    request.url.contains("/mobile/episodes.php") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        """{"episodes":[]}"""
                    )
                    else -> OttMirrorClient.HttpResponseSpec(404, request.url, emptyMap(), "")
                }
            }
        }

        val meta = OttMirrorClient.getMeta(OttMirrorClient.OttProvider.NETFLIX, "mini1||Mini Show")
        assertNotNull(meta)
        val eps = OttMirrorClient.getEpisodes(OttMirrorClient.OttProvider.NETFLIX, meta!!.linkList.first().episodesLink)
        assertEquals(1, eps.size)
        assertEquals("ep101", eps.first().id)
    }

    @Test
    fun `resolvePlayerQualityPill always shows Auto or decoded live resolution instead of blank`() {
        val initialAuto = NativePlayerEngine.PlayerUiState()
        assertEquals("Auto", resolvePlayerQualityPill(initialAuto, "Auto"))

        val live720 = NativePlayerEngine.PlayerUiState(activeVideoWidth = 1280, activeVideoHeight = 720)
        assertEquals("720p HD", resolvePlayerQualityPill(live720, "Auto"))

        val live1080 = NativePlayerEngine.PlayerUiState(activeVideoWidth = 1920, activeVideoHeight = 804)
        assertEquals("1080p FHD", resolvePlayerQualityPill(live1080, "Auto"))

        val manual480 = NativePlayerEngine.PlayerUiState(
            videoQualities = listOf(
                NativePlayerEngine.VideoQualityInfo(index = -1, label = "Auto (Adaptive)", resolution = "Auto", bitrateText = "", isSelected = false),
                NativePlayerEngine.VideoQualityInfo(index = 0, label = "480p", resolution = "854x480", bitrateText = "1.0 Mbps", isSelected = true)
            ),
            selectedQualityIndex = 0,
            activeVideoWidth = 1280,
            activeVideoHeight = 720
        )
        assertEquals("480p SD", resolvePlayerQualityPill(manual480, "Auto"))
    }

    @Test
    fun `CatalogProviderManager routes ALL_DEFAULT to OTT_COMBINED only in OTT_MIRRORS mode`() {
        val sampleProviders = listOf(
            CatalogProviderInfo(value = "hdhub4u", displayName = "HDHub4u"),
            CatalogProviderInfo(value = "netflixMirror", displayName = "Netflix Mirror")
        )
        CatalogProviderManager.resetForTest(
            providers = sampleProviders,
            selectedId = CatalogProviderManager.ALL_DEFAULT,
            sourceMode = StreamingSourceMode.MULTI_CLOUD
        )
        assertEquals(CatalogProviderManager.ALL_DEFAULT, CatalogProviderManager.getEffectiveCatalogProviderId())

        CatalogProviderManager.updateStreamingSourceMode(StreamingSourceMode.OTT_MIRRORS)
        assertEquals(CatalogProviderManager.OTT_COMBINED, CatalogProviderManager.getEffectiveCatalogProviderId())
        assertEquals(CatalogProviderManager.ALL_DEFAULT, CatalogProviderManager.getSelectedProviderId())

        // Explicit single provider still overrides OTT_COMBINED even when OTT_MIRRORS is active
        CatalogProviderManager.selectProvider("hdhub4u")
        assertEquals("hdhub4u", CatalogProviderManager.getEffectiveCatalogProviderId())

        // Returning to ALL_DEFAULT restores OTT_COMBINED while OTT_MIRRORS is active
        CatalogProviderManager.selectProvider(CatalogProviderManager.ALL_DEFAULT)
        assertEquals(CatalogProviderManager.OTT_COMBINED, CatalogProviderManager.getEffectiveCatalogProviderId())

        // Switching Streaming Source Mode back to MULTI_CLOUD restores TMDB ALL_DEFAULT catalog
        CatalogProviderManager.updateStreamingSourceMode(StreamingSourceMode.MULTI_CLOUD)
        assertEquals(CatalogProviderManager.ALL_DEFAULT, CatalogProviderManager.getEffectiveCatalogProviderId())
    }

    @Test
    fun `parseHtmlTrays parses live tray-title and data-post markup while skipping UI switcher headers`() {
        val sampleHtml = """
            <h2 class="switcher-title">NETFLIX</h2>
            <h2 class="switcher-title">PrimeVideo</h2>
            <h2 class="switcher-title">Disney+ HotStar</h2>
            <h2 class="tray-title"><a class="tray-link" href="#">Trending Now</a></h2>
            <article class="card">
              <a class="post-data" data-post="7001" href="#">
                <img data-src="https://imgcdn.kim/poster/v/7001.jpg" alt="" />
              </a>
            </article>
            <article class="card">
              <a class="post-data" data-post="7002" href="#">
                <img data-src="//imgcdn.kim/poster/v/7002.jpg" alt="Stranger Things" />
              </a>
            </article>
        """.trimIndent()

        val rows = OttMirrorClient.parseHtmlTrays(
            html = sampleHtml,
            provider = OttMirrorClient.OttProvider.NETFLIX,
            surface = OttMirrorClient.OttSurface.HOME,
            baseOrigin = "https://net89.cc"
        )
        assertEquals(1, rows.size)
        val row = rows.first()
        assertEquals("Trending Now", row.title)
        assertEquals("OTT|HOME|netflixMirror|Trending Now", row.filter)
        assertEquals(2, row.posts.size)
        assertEquals("netflixMirror", row.posts[0].providerId)
        assertEquals("Netflix", row.posts[0].durationText)
        assertEquals("7001||", row.posts[0].link)
        assertEquals("https://imgcdn.kim/poster/v/7001.jpg", row.posts[0].imageUrl)
        assertEquals("https://imgcdn.kim/poster/v/7002.jpg", row.posts[1].imageUrl)
        assertEquals("Stranger Things", row.posts[1].title)
    }

    @Test
    fun `combined OTT catalog interleaves surfaces enriches blank card titles and scopes Movies vs Series vs Search`() = runBlocking {
        OttMirrorClient.seedSessionForTest("https://net89.cc", "tok111::h222::1799999999::ni::m")
        OttMirrorClient.baseUrlOverrideForTest = "https://net89.cc"

        OttMirrorClient.transportOverrideForTest = object : OttMirrorClient.HttpTransport {
            override suspend fun execute(request: OttMirrorClient.HttpRequestSpec): OttMirrorClient.HttpResponseSpec {
                val cookie = request.headers["Cookie"].orEmpty()
                val ottTag = when {
                    cookie.contains("ott=pv") -> "pv"
                    cookie.contains("ott=dp") -> "dp"
                    else -> "nf"
                }
                return when {
                    request.url.contains("/mobile/home") -> {
                        val (trayTitle, postId, poster) = when (ottTag) {
                            "pv" -> Triple("Amazon Originals", "pv1", "https://imgcdn.kim/pv/pv1.jpg")
                            "dp" -> Triple("Hotstar Specials", "dp1", "https://imgcdn.kim/hs/dp1.jpg")
                            else -> Triple("Top 10 Today", "nf1", "https://imgcdn.kim/poster/v/nf1.jpg")
                        }
                        OttMirrorClient.HttpResponseSpec(
                            200,
                            request.url,
                            emptyMap(),
                            """
                            <h2 class="tray-title"><a class="tray-link">$trayTitle</a></h2>
                            <article><a data-post="$postId"><img data-src="$poster" /></a></article>
                            """.trimIndent()
                        )
                    }
                    request.url.contains("/mobile/movies") -> {
                        val (trayTitle, postId) = when (ottTag) {
                            "pv" -> "Prime Action Movies" to "pvm1"
                            "dp" -> "Disney+ Hit Films" to "dpm1"
                            else -> "Netflix Blockbuster Movies" to "nfm1"
                        }
                        OttMirrorClient.HttpResponseSpec(
                            200,
                            request.url,
                            emptyMap(),
                            """
                            <h2 class="tray-title"><a class="tray-link">$trayTitle</a></h2>
                            <article><a data-post="$postId"><img data-src="https://imgcdn.kim/$postId.jpg" /></a></article>
                            """.trimIndent()
                        )
                    }
                    request.url.contains("/mobile/series") -> {
                        val (trayTitle, postId) = when (ottTag) {
                            "pv" -> "Panchayat Series" to "pvs1"
                            "dp" -> "Hotstar Series" to "dps1"
                            else -> "From Series" to "nfs1"
                        }
                        OttMirrorClient.HttpResponseSpec(
                            200,
                            request.url,
                            emptyMap(),
                            """
                            <h2 class="tray-title"><a class="tray-link">$trayTitle</a></h2>
                            <article><a data-post="$postId"><img data-src="https://imgcdn.kim/$postId.jpg" /></a></article>
                            """.trimIndent()
                        )
                    }
                    request.url.contains("post.php?id=nf1") ->
                        OttMirrorClient.HttpResponseSpec(200, request.url, emptyMap(), """{"status":"y","title":"Drishyam: The Conclusion","year":"2026"}""")
                    request.url.contains("post.php?id=pv1") ->
                        OttMirrorClient.HttpResponseSpec(200, request.url, emptyMap(), """{"status":"y","title":"Mirzapur","year":"2024"}""")
                    request.url.contains("post.php?id=dp1") ->
                        OttMirrorClient.HttpResponseSpec(200, request.url, emptyMap(), """{"status":"y","title":"Special Ops","year":"2025"}""")
                    request.url.contains("post.php?id=nfm1") ->
                        OttMirrorClient.HttpResponseSpec(200, request.url, emptyMap(), """{"status":"y","title":"Extraction 2","year":"2023"}""")
                    request.url.contains("post.php?id=pvs1") ->
                        OttMirrorClient.HttpResponseSpec(200, request.url, emptyMap(), """{"status":"y","title":"Panchayat","year":"2024"}""")
                    request.url.contains("/mobile/pv/search.php") ->
                        OttMirrorClient.HttpResponseSpec(200, request.url, emptyMap(), """{"status":"y","searchResult":[{"id":"pv99","t":"Panchayat"}]}""")
                    request.url.contains("/mobile/hs/search.php") ->
                        OttMirrorClient.HttpResponseSpec(200, request.url, emptyMap(), """{"status":"y","searchResult":[{"id":"dp99","t":"Aarya"}]}""")
                    request.url.contains("/mobile/search.php") ->
                        OttMirrorClient.HttpResponseSpec(200, request.url, emptyMap(), """{"status":"y","searchResult":[{"id":"nf99","t":"From"}]}""")
                    else -> OttMirrorClient.HttpResponseSpec(404, request.url, emptyMap(), "")
                }
            }
        }

        // 1. Combined Home interleaves NF, PV, DP and resolves titles from post.php
        val homeRows = OttMirrorClient.getCombinedSurfaceRows(surface = OttMirrorClient.OttSurface.HOME)
        assertEquals(3, homeRows.size)
        assertEquals(
            setOf("netflixMirror", "primeMirror", "disneyMirror"),
            homeRows.flatMap { it.posts }.map { it.providerId }.toSet()
        )
        assertEquals("Drishyam: The Conclusion", homeRows[0].posts.first().title)
        assertEquals("Mirzapur", homeRows[1].posts.first().title)
        assertEquals("Special Ops", homeRows[2].posts.first().title)

        // 2. Single-platform Home filter restricts to Prime Video only
        val primeHome = OttMirrorClient.getCombinedSurfaceRows(
            surface = OttMirrorClient.OttSurface.HOME,
            filterProvider = OttMirrorClient.OttProvider.PRIME
        )
        assertEquals(1, primeHome.size)
        assertEquals("primeMirror", primeHome.first().posts.first().providerId)

        // 3. Movies surface vs Series surface sections & posts stay strictly separated
        val movieSections = OttMirrorClient.getCombinedBrowseSections(OttMirrorClient.OttSurface.MOVIES)
        assertEquals("All Movies", movieSections.first().title)
        val movieAllPosts = OttMirrorClient.getCombinedBrowsePosts("OTT_ALL|MOVIES", OttMirrorClient.OttSurface.MOVIES)
        assertEquals(setOf("Extraction 2", ""), movieAllPosts.map { it.title }.toSet())
        assertTrue(movieAllPosts.any { it.link.startsWith("nfm1||") })
        assertTrue(movieAllPosts.none { it.link.startsWith("nfs1||") })

        val primeSeriesPosts = OttMirrorClient.getCombinedBrowsePosts("OTT_PLATFORM|SERIES|primeMirror", OttMirrorClient.OttSurface.SERIES)
        assertEquals(1, primeSeriesPosts.size)
        assertEquals("Panchayat", primeSeriesPosts.first().title)
        assertEquals("Prime Video", primeSeriesPosts.first().durationText)

        // 4. Combined Search aggregates all 3 mirrors cleanly with platform filter support
        val allSearch = OttMirrorClient.searchCombinedPosts("a")
        assertEquals(listOf("From", "Panchayat", "Aarya"), allSearch.map { it.title })
        assertEquals(listOf("Netflix", "Prime Video", "Disney+"), allSearch.map { it.durationText })

        val netflixOnlySearch = OttMirrorClient.searchCombinedPosts("a", filterProvider = OttMirrorClient.OttProvider.NETFLIX)
        assertEquals(listOf("From"), netflixOnlySearch.map { it.title })
    }

    @Test
    fun `OTT artwork pipeline upgrades low-res mirror URLs and enriches Hero Search and Details with HD posters`() = runBlocking {
        assertEquals(
            "https://imgcdn.kim/nf/v/341/81446288.jpg",
            OttMirrorClient.upgradeMirrorImageUrl("http://imgcdn.kim/nf/v/200/81446288.jpg", "81446288", OttMirrorClient.OttProvider.NETFLIX)
        )
        assertEquals(
            "https://imgcdn.kim/poster/h/81446288.jpg",
            OttMirrorClient.upgradeMirrorImageUrl("https://imgcdn.kim/poster/341/81446288.jpg", "81446288", OttMirrorClient.OttProvider.NETFLIX)
        )
        assertTrue(OttMirrorClient.isLowResMirrorUrl("https://imgcdn.kim/nf/v/341/81446288.jpg"))
        assertTrue(OttMirrorClient.isLowResMirrorUrl("https://imgcdn.kim/hs/v/166/abc.jpg"))
        org.junit.Assert.assertFalse(OttMirrorClient.isLowResMirrorUrl("https://image.tmdb.org/t/p/w780/jolly.jpg"))
        org.junit.Assert.assertFalse(OttMirrorClient.isLowResMirrorUrl("https://imgcdn.kim/poster/h/81446288.jpg"))

        OttMirrorClient.seedSessionForTest("https://net89.cc", "tok111::h222::1799999999::ni::m")
        OttMirrorClient.baseUrlOverrideForTest = "https://net89.cc"
        OttMirrorClient.transportOverrideForTest = object : OttMirrorClient.HttpTransport {
            override suspend fun execute(request: OttMirrorClient.HttpRequestSpec): OttMirrorClient.HttpResponseSpec {
                return when {
                    request.url.contains("/mobile/home") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        """
                        <h2 class="tray-title"><a class="tray-link">Indian Comedy Movies</a></h2>
                        <article><a data-post="9901"><img data-src="https://imgcdn.kim/nf/v/200/9901.jpg" /></a></article>
                        """.trimIndent()
                    )
                    request.url.contains("post.php?id=9901") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        """{"status":"y","title":"Jolly LLB 3","year":"2025","type":"m"}"""
                    )
                    request.url.contains("/mobile/search.php") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        """{"status":"y","searchResult":[{"id":"9901","t":"Jolly LLB 3","y":"2025"}]}"""
                    )
                    else -> OttMirrorClient.HttpResponseSpec(404, request.url, emptyMap(), "")
                }
            }
        }
        OttMirrorClient.tmdbArtworkLookupOverrideForTest = { title, _, _ ->
            if (title == "Jolly LLB 3") {
                OttMirrorClient.TmdbArtworkMatch(
                    tmdbId = 1244492,
                    posterUrl = "https://image.tmdb.org/t/p/w780/jolly3_hd.jpg",
                    backdropUrl = "https://image.tmdb.org/t/p/w1280/jolly3_backdrop.jpg"
                )
            } else {
                null
            }
        }

        val rows = OttMirrorClient.fetchSurfaceTrays(OttMirrorClient.OttProvider.NETFLIX, OttMirrorClient.OttSurface.HOME)
        assertEquals(1, rows.size)
        val card = rows.first().posts.first()
        assertEquals("Jolly LLB 3", card.title)
        assertEquals("https://image.tmdb.org/t/p/w780/jolly3_hd.jpg", card.imageUrl)
        assertEquals("https://image.tmdb.org/t/p/w1280/jolly3_backdrop.jpg", card.backdropUrl)

        val meta = OttMirrorClient.getMeta(OttMirrorClient.OttProvider.NETFLIX, "9901||Jolly LLB 3")
        assertNotNull(meta)
        assertEquals(1244492, meta!!.tmdbId)
        assertEquals("https://image.tmdb.org/t/p/w780/jolly3_hd.jpg", meta.posterUrl)
        assertEquals("https://image.tmdb.org/t/p/w1280/jolly3_backdrop.jpg", meta.backdropUrl)

        val searchPosts = OttMirrorClient.searchPosts(OttMirrorClient.OttProvider.NETFLIX, "Jolly LLB 3")
        assertEquals(1, searchPosts.size)
        assertEquals("https://image.tmdb.org/t/p/w780/jolly3_hd.jpg", searchPosts.first().imageUrl)
    }

    @Test
    fun `fast OTT loader skips blocking per-item metadata and Movies vs Series tabs strictly separate movies and shows`() = runBlocking {
        OttMirrorClient.seedSessionForTest("https://net89.cc", "tok111::h222::1799999999::ni::m")
        OttMirrorClient.baseUrlOverrideForTest = "https://net89.cc"
        val postCalls = AtomicInteger(0)

        OttMirrorClient.transportOverrideForTest = object : OttMirrorClient.HttpTransport {
            override suspend fun execute(request: OttMirrorClient.HttpRequestSpec): OttMirrorClient.HttpResponseSpec {
                return when {
                    request.url.contains("/mobile/home") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        """
                        <h2 class="tray-title"><a class="tray-link">Trending Now</a></h2>
                        <article><a data-post="m1"><img data-src="https://imgcdn.kim/nf/v/200/m1.jpg" /></a></article>
                        """.trimIndent()
                    )
                    request.url.contains("/mobile/movies") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        """
                        <h2 class="tray-title"><a class="tray-link">US TV Shows</a></h2>
                        <article><a data-post="t_tray"><img data-src="https://imgcdn.kim/nf/v/200/t_tray.jpg" alt="Stranger Things" /></a></article>
                        <h2 class="tray-title"><a class="tray-link">Top 10 Today</a></h2>
                        <article><a data-post="m_mix"><img data-src="https://imgcdn.kim/nf/v/200/m_mix.jpg" /></a></article>
                        <article><a data-post="t_mix"><img data-src="https://imgcdn.kim/nf/v/200/t_mix.jpg" /></a></article>
                        """.trimIndent()
                    )
                    request.url.contains("/mobile/series") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        """
                        <h2 class="tray-title"><a class="tray-link">Blockbuster Movies</a></h2>
                        <article><a data-post="m_tray"><img data-src="https://imgcdn.kim/nf/v/200/m_tray.jpg" alt="Extraction 2" /></a></article>
                        <h2 class="tray-title"><a class="tray-link">Top 10 Today</a></h2>
                        <article><a data-post="m_mix"><img data-src="https://imgcdn.kim/nf/v/200/m_mix.jpg" /></a></article>
                        <article><a data-post="t_mix"><img data-src="https://imgcdn.kim/nf/v/200/t_mix.jpg" /></a></article>
                        """.trimIndent()
                    )
                    request.url.contains("post.php?id=m1") -> {
                        postCalls.incrementAndGet()
                        OttMirrorClient.HttpResponseSpec(200, request.url, emptyMap(), """{"status":"y","title":"Home Movie","type":"m"}""")
                    }
                    request.url.contains("post.php?id=m_mix") -> {
                        postCalls.incrementAndGet()
                        OttMirrorClient.HttpResponseSpec(200, request.url, emptyMap(), """{"status":"y","title":"Jolly LLB 3","year":"2025","type":"m","episodes":[null]}""")
                    }
                    request.url.contains("post.php?id=t_mix") -> {
                        postCalls.incrementAndGet()
                        OttMirrorClient.HttpResponseSpec(200, request.url, emptyMap(), """{"status":"y","title":"From","year":"2022","type":"t","season":[{"s":"1","id":"s1"}]}""")
                    }
                    else -> OttMirrorClient.HttpResponseSpec(404, request.url, emptyMap(), "")
                }
            }
        }

        // 1. Fast loader returns Home rows immediately with ZERO post.php blocking calls
        val fastHome = OttMirrorClient.getCombinedSurfaceRowsFast(OttMirrorClient.OttSurface.HOME)
        assertTrue(fastHome.isNotEmpty())
        assertEquals(0, postCalls.get())

        // 2. Background enrich resolves missing Home title cleanly
        val enrichedHome = OttMirrorClient.enrichCombinedSurfaceRows(OttMirrorClient.OttSurface.HOME)
        assertEquals("Home Movie", enrichedHome.first().posts.first().title)
        assertTrue(postCalls.get() >= 1)

        // 3. Movies tab strictly excludes TV Show trays ("US TV Shows") AND type="t" items ("From")
        val moviePosts = OttMirrorClient.getCombinedBrowsePosts("OTT_ALL|MOVIES", OttMirrorClient.OttSurface.MOVIES)
        assertTrue(moviePosts.any { it.title == "Jolly LLB 3" })
        assertTrue(moviePosts.none { it.title == "From" || it.title == "Stranger Things" })

        // 4. TV Shows tab strictly excludes Movie trays ("Blockbuster Movies") AND type="m" items ("Jolly LLB 3")
        val seriesPosts = OttMirrorClient.getCombinedBrowsePosts("OTT_ALL|SERIES", OttMirrorClient.OttSurface.SERIES)
        assertEquals(listOf("From"), seriesPosts.map { it.title }.distinct())
        assertTrue(seriesPosts.none { it.title == "Jolly LLB 3" || it.title == "Extraction 2" })
    }

    @Test
    fun `resolveMissingPostMetadata resolves titles for all grid cards beyond preview limit and ignores placeholder alts`() = runBlocking {
        val trayHtml = """
            <h2 class="tray-title"><a class="tray-link">Animation</a></h2>
            <article><a data-post="a1" title="Sing: Holiday Dance-Off"><img data-src="https://imgcdn.kim/nf/v/200/a1.jpg" alt="poster" /></a></article>
            <article><a data-post="a2"><img data-src="https://imgcdn.kim/nf/v/200/a2.jpg" alt="Netflix" /></a></article>
            <article><a data-post="a3"><img data-src="https://imgcdn.kim/nf/v/200/a3.jpg" /></a></article>
        """.trimIndent()
        val parsed = OttMirrorClient.parseHtmlTrays(trayHtml, OttMirrorClient.OttProvider.NETFLIX, OttMirrorClient.OttSurface.HOME)
        assertEquals(1, parsed.size)
        val initialPosts = parsed.first().posts
        assertEquals("Sing: Holiday Dance-Off", initialPosts[0].title)
        assertEquals("", initialPosts[1].title) // ignored placeholder "Netflix"
        assertEquals("", initialPosts[2].title)

        OttMirrorClient.seedSessionForTest("https://net89.cc", "tok111::h222::1799999999::ni::m")
        OttMirrorClient.baseUrlOverrideForTest = "https://net89.cc"
        OttMirrorClient.transportOverrideForTest = object : OttMirrorClient.HttpTransport {
            override suspend fun execute(request: OttMirrorClient.HttpRequestSpec): OttMirrorClient.HttpResponseSpec {
                return when {
                    request.url.contains("post.php?id=a2") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        """{"status":"y","title":"Hotel Transylvania","year":"2012","type":"m"}"""
                    )
                    request.url.contains("post.php?id=a3") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        """{"status":"y","title":"Kung Fu Panda","year":"2008","type":"m"}"""
                    )
                    else -> OttMirrorClient.HttpResponseSpec(404, request.url, emptyMap(), "")
                }
            }
        }

        val resolved = OttMirrorClient.resolveMissingPostMetadata(initialPosts)
        assertEquals(
            listOf("Sing: Holiday Dance-Off", "Hotel Transylvania", "Kung Fu Panda"),
            resolved.map { it.title }
        )
        assertEquals("2012", resolved[1].tag)
        assertEquals("2008", resolved[2].tag)
    }

    @Test
    fun `OTT Movies and TV Shows tabs paginate across multiple pages cleanly`() = runBlocking {
        OttMirrorClient.seedSessionForTest("https://net89.cc", "tok111::h222::1799999999::ni::m")
        OttMirrorClient.baseUrlOverrideForTest = "https://net89.cc"

        val movieCardsHtml = (1..35).joinToString("\n") { idx ->
            """<article><a data-post="mv$idx" title="Movie $idx"><img data-src="https://imgcdn.kim/nf/v/200/mv$idx.jpg" /></a></article>"""
        }
        val tvCardsHtml = (1..35).joinToString("\n") { idx ->
            """<article><a data-post="tv$idx" title="Series $idx Season 1"><img data-src="https://imgcdn.kim/nf/v/200/tv$idx.jpg" /></a></article>"""
        }

        OttMirrorClient.transportOverrideForTest = object : OttMirrorClient.HttpTransport {
            override suspend fun execute(request: OttMirrorClient.HttpRequestSpec): OttMirrorClient.HttpResponseSpec {
                val cookie = request.headers["Cookie"].orEmpty()
                return when {
                    request.url.contains("/mobile/movies") -> {
                        val body = if (!cookie.contains("ott=pv") && !cookie.contains("ott=dp")) {
                            """<h2 class="tray-title"><a class="tray-link">Blockbuster Movies</a></h2>$movieCardsHtml"""
                        } else {
                            ""
                        }
                        OttMirrorClient.HttpResponseSpec(200, request.url, emptyMap(), body)
                    }
                    request.url.contains("/mobile/series") -> {
                        val body = if (!cookie.contains("ott=pv") && !cookie.contains("ott=dp")) {
                            """<h2 class="tray-title"><a class="tray-link">TV Shows</a></h2>$tvCardsHtml"""
                        } else {
                            ""
                        }
                        OttMirrorClient.HttpResponseSpec(200, request.url, emptyMap(), body)
                    }
                    request.url.contains("/mobile/home") -> OttMirrorClient.HttpResponseSpec(200, request.url, emptyMap(), "")
                    else -> OttMirrorClient.HttpResponseSpec(404, request.url, emptyMap(), "")
                }
            }
        }

        val page1 = OttMirrorClient.getCombinedBrowsePage(
            filter = "OTT_ALL|MOVIES",
            page = 1,
            pageSize = 30,
            fallbackSurface = OttMirrorClient.OttSurface.MOVIES
        )
        assertEquals(2, page1.totalPages)
        assertEquals(30, page1.posts.size)
        assertEquals("Movie 1", page1.posts.first().title)
        assertEquals("Movie 30", page1.posts.last().title)

        val page2 = OttMirrorClient.getCombinedBrowsePage(
            filter = "OTT_ALL|MOVIES",
            page = 2,
            pageSize = 30,
            fallbackSurface = OttMirrorClient.OttSurface.MOVIES
        )
        assertEquals(2, page2.totalPages)
        assertEquals(5, page2.posts.size)
        assertEquals("Movie 31", page2.posts.first().title)
        assertEquals("Movie 35", page2.posts.last().title)

        val tvPage2 = OttMirrorClient.getCombinedBrowsePage(
            filter = "OTT_ALL|SERIES",
            page = 2,
            pageSize = 30,
            fallbackSurface = OttMirrorClient.OttSurface.SERIES
        )
        assertEquals(2, tvPage2.totalPages)
        assertEquals(5, tvPage2.posts.size)
        assertEquals("Series 31 Season 1", tvPage2.posts.first().title)
    }

    @Test
    fun `pagination scans forward past wrong-type items without false last page error`() = runBlocking {
        OttMirrorClient.seedSessionForTest("https://net89.cc", "tok111::h222::1799999999::ni::m")
        OttMirrorClient.baseUrlOverrideForTest = "https://net89.cc"

        val page1Cards = (1..10).joinToString("\n") { idx ->
            """<article><a data-post="mv$idx" title="Valid Movie $idx"><img data-src="https://imgcdn.kim/nf/v/200/mv$idx.jpg" /></a></article>"""
        }
        val mixedSeriesBlock = (1..20).joinToString("\n") { idx ->
            """<article><a data-post="mix$idx"><img data-src="https://imgcdn.kim/nf/v/200/mix$idx.jpg" /></a></article>"""
        }
        val tailMovies = (11..14).joinToString("\n") { idx ->
            """<article><a data-post="mv$idx"><img data-src="https://imgcdn.kim/nf/v/200/mv$idx.jpg" /></a></article>"""
        }

        OttMirrorClient.transportOverrideForTest = object : OttMirrorClient.HttpTransport {
            override suspend fun execute(request: OttMirrorClient.HttpRequestSpec): OttMirrorClient.HttpResponseSpec {
                val cookie = request.headers["Cookie"].orEmpty()
                return when {
                    request.url.contains("/mobile/movies") -> {
                        val body = if (!cookie.contains("ott=pv") && !cookie.contains("ott=dp")) {
                            """<h2 class="tray-title"><a class="tray-link">Action Movies</a></h2>$page1Cards$mixedSeriesBlock$tailMovies"""
                        } else {
                            ""
                        }
                        OttMirrorClient.HttpResponseSpec(200, request.url, emptyMap(), body)
                    }
                    request.url.contains("/mobile/home") -> OttMirrorClient.HttpResponseSpec(200, request.url, emptyMap(), "")
                    request.url.contains("post.php?id=mix") -> {
                        OttMirrorClient.HttpResponseSpec(200, request.url, emptyMap(), """{"status":"y","title":"Wrong Type Show","year":"2024","type":"t"}""")
                    }
                    request.url.contains("post.php?id=mv") -> {
                        val id = request.url.substringAfter("post.php?id=").substringBefore("&")
                        OttMirrorClient.HttpResponseSpec(200, request.url, emptyMap(), """{"status":"y","title":"Tail Movie $id","year":"2025","type":"m"}""")
                    }
                    else -> OttMirrorClient.HttpResponseSpec(404, request.url, emptyMap(), "")
                }
            }
        }

        val page2 = OttMirrorClient.getCombinedBrowsePage(
            filter = "OTT_ALL|MOVIES",
            page = 2,
            pageSize = 10,
            fallbackSurface = OttMirrorClient.OttSurface.MOVIES
        )
        assertTrue(page2.posts.isNotEmpty())
        assertEquals(listOf("Tail Movie mv11", "Tail Movie mv12", "Tail Movie mv13", "Tail Movie mv14"), page2.posts.map { it.title })
        assertTrue(page2.totalPages >= 2)
    }

    @Test
    fun `getMeta and getEpisodes populate in-memory caches and non-blocking mode skips TMDB`() = runBlocking {
        OttMirrorClient.seedSessionForTest("https://net89.cc", "tok111::h222::1799999999::ni::m")
        OttMirrorClient.baseUrlOverrideForTest = "https://net89.cc"
        val postCalls = java.util.concurrent.atomic.AtomicInteger(0)
        val epCalls = java.util.concurrent.atomic.AtomicInteger(0)
        val tmdbCalls = java.util.concurrent.atomic.AtomicInteger(0)

        OttMirrorClient.tmdbArtworkLookupOverrideForTest = { title, _, _ ->
            tmdbCalls.incrementAndGet()
            OttMirrorClient.TmdbArtworkMatch(555, "https://tmdb.test/p.jpg", "https://tmdb.test/b.jpg")
        }
        OttMirrorClient.transportOverrideForTest = object : OttMirrorClient.HttpTransport {
            override suspend fun execute(request: OttMirrorClient.HttpRequestSpec): OttMirrorClient.HttpResponseSpec {
                return when {
                    request.url.contains("post.php?id=s500") -> {
                        postCalls.incrementAndGet()
                        OttMirrorClient.HttpResponseSpec(
                            200,
                            request.url,
                            emptyMap(),
                            """{"status":"y","title":"Cache Show","year":"2025","type":"t","season":[{"id":"s500_1","s":"1"}]}"""
                        )
                    }
                    request.url.contains("episodes.php?s=s500_1") -> {
                        epCalls.incrementAndGet()
                        OttMirrorClient.HttpResponseSpec(
                            200,
                            request.url,
                            emptyMap(),
                            """{"episodes":[{"id":"ep1","ep":"1","t":"Pilot"}],"nextPageShow":0}"""
                        )
                    }
                    else -> OttMirrorClient.HttpResponseSpec(404, request.url, emptyMap(), "")
                }
            }
        }

        val fastMeta = OttMirrorClient.getMeta(
            provider = OttMirrorClient.OttProvider.NETFLIX,
            postLink = "s500|nf|",
            resolveTmdbArtwork = false
        )
        assertNotNull(fastMeta)
        assertEquals(1, postCalls.get())
        assertEquals(0, tmdbCalls.get())
        assertEquals(null, fastMeta?.tmdbId)
        assertNotNull(OttMirrorClient.getCachedMeta(OttMirrorClient.OttProvider.NETFLIX, "s500|nf|"))

        // Second getMeta(resolveTmdbArtwork=false) hits metaCache with 0 extra network calls
        OttMirrorClient.getMeta(OttMirrorClient.OttProvider.NETFLIX, "s500|nf|", resolveTmdbArtwork = false)
        assertEquals(1, postCalls.get())

        // Background artwork upgrade hits TMDB once without re-calling post.php
        val upgraded = OttMirrorClient.enrichMetaArtwork(OttMirrorClient.OttProvider.NETFLIX, fastMeta!!)
        assertEquals(1, postCalls.get())
        assertEquals(1, tmdbCalls.get())
        assertEquals(555, upgraded.tmdbId)
        assertEquals(555, OttMirrorClient.getCachedMeta(OttMirrorClient.OttProvider.NETFLIX, "s500|nf|")?.tmdbId)

        // Episodes cache avoids duplicate episodes.php calls
        val ep1 = OttMirrorClient.getEpisodes(OttMirrorClient.OttProvider.NETFLIX, "s500_1|s500|nf|Cache+Show|1")
        val ep2 = OttMirrorClient.getEpisodes(OttMirrorClient.OttProvider.NETFLIX, "s500_1|s500|nf|Cache+Show|1")
        assertEquals(1, ep1.size)
        assertEquals(ep1, ep2)
        assertEquals(1, epCalls.get())
    }

    @Test
    fun `enrichMetaArtwork resolves and caches official logoUrl`() = runBlocking {
        OttMirrorClient.seedSessionForTest("https://net89.cc", "tok111::h222::1799999999::ni::m")
        OttMirrorClient.baseUrlOverrideForTest = "https://net89.cc"
        OttMirrorClient.tmdbArtworkLookupOverrideForTest = { _, _, _ ->
            OttMirrorClient.TmdbArtworkMatch(808, "https://tmdb.test/p.jpg", "https://tmdb.test/b.jpg")
        }
        OttMirrorClient.tmdbLogoLookupOverrideForTest = { tmdbId, isSeries ->
            if (tmdbId == 808 && !isSeries) "https://image.tmdb.org/t/p/w500/evil_dead_burn_logo.png" else null
        }
        OttMirrorClient.transportOverrideForTest = object : OttMirrorClient.HttpTransport {
            override suspend fun execute(request: OttMirrorClient.HttpRequestSpec): OttMirrorClient.HttpResponseSpec {
                return if (request.url.contains("post.php?id=ed99")) {
                    OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        """{"status":"y","title":"Evil Dead Burn","year":"2026","type":"m"}"""
                    )
                } else {
                    OttMirrorClient.HttpResponseSpec(404, request.url, emptyMap(), "")
                }
            }
        }

        val fastMeta = OttMirrorClient.getMeta(
            provider = OttMirrorClient.OttProvider.NETFLIX,
            postLink = "ed99|nf|Evil+Dead+Burn",
            resolveTmdbArtwork = false
        )!!
        assertEquals("", fastMeta.logoUrl)

        val enriched = OttMirrorClient.enrichMetaArtwork(OttMirrorClient.OttProvider.NETFLIX, fastMeta)
        assertEquals("https://image.tmdb.org/t/p/w500/evil_dead_burn_logo.png", enriched.logoUrl)
        assertEquals(
            "https://image.tmdb.org/t/p/w500/evil_dead_burn_logo.png",
            OttMirrorClient.getCachedMeta(OttMirrorClient.OttProvider.NETFLIX, "ed99|nf|")?.logoUrl
        )
    }

    @Test
    fun `site cookies persist across calls and Cloudflare 403 does not wipe valid session token`() = runBlocking {
        OttMirrorClient.baseUrlOverrideForTest = "https://net89.cc"
        OttMirrorClient.handshakePollIntervalMsForTest = 1L
        OttMirrorClient.handshakeMaxWaitMsForTest = 500L

        val observedPostCookies = mutableListOf<String>()
        var unlockCount = 0

        OttMirrorClient.transportOverrideForTest = object : OttMirrorClient.HttpTransport {
            override suspend fun execute(request: OttMirrorClient.HttpRequestSpec): OttMirrorClient.HttpResponseSpec {
                return when {
                    request.url.contains("/mobile/home") -> {
                        OttMirrorClient.HttpResponseSpec(
                            200,
                            request.url,
                            mapOf("Set-Cookie" to listOf("PHPSESSID=php_sess_999; path=/")),
                            """<html><body data-addhash="add123"></body></html>"""
                        )
                    }
                    request.url.contains("userver") -> {
                        OttMirrorClient.HttpResponseSpec(200, request.url, emptyMap(), "ok")
                    }
                    request.url.contains("verify2.php") -> {
                        unlockCount++
                        OttMirrorClient.HttpResponseSpec(
                            200,
                            request.url,
                            mapOf(
                                "Set-Cookie" to listOf(
                                    "t_hash_t=tok111%3A%3Ah222%3A%3A1799999999%3A%3Ani%3A%3Am; path=/",
                                    "PHPSESSID=php_sess_verified; path=/"
                                )
                            ),
                            """{"statusup":"All Done"}"""
                        )
                    }
                    request.url.contains("post.php?id=cf403") -> {
                        observedPostCookies.add(request.headers["Cookie"].orEmpty())
                        OttMirrorClient.HttpResponseSpec(
                            403,
                            request.url,
                            mapOf("Server" to listOf("cloudflare")),
                            "<html>Just a moment... cf-challenge-running</html>"
                        )
                    }
                    request.url.contains("post.php?id=ok1") -> {
                        observedPostCookies.add(request.headers["Cookie"].orEmpty())
                        OttMirrorClient.HttpResponseSpec(
                            200,
                            request.url,
                            emptyMap(),
                            """{"status":"y","title":"Ok Movie","year":"2026","type":"m"}"""
                        )
                    }
                    else -> OttMirrorClient.HttpResponseSpec(404, request.url, emptyMap(), "")
                }
            }
        }

        val token = OttMirrorClient.ensureSessionToken()
        assertEquals("tok111::h222::1799999999::ni::m", token)
        assertEquals(1, unlockCount)

        // Cloudflare 403 in non-interactive background call must NOT wipe valid t_hash_t or force re-unlock
        val cfMeta = OttMirrorClient.getMeta(OttMirrorClient.OttProvider.NETFLIX, "cf403|nf|", allowWafPrompt = false, resolveTmdbArtwork = false)
        assertEquals(null, cfMeta)
        assertEquals(1, unlockCount)

        // Subsequent normal call still has valid token AND persisted PHPSESSID without re-running unlockMobileSession
        val okMeta = OttMirrorClient.getMeta(OttMirrorClient.OttProvider.NETFLIX, "ok1|nf|", allowWafPrompt = false, resolveTmdbArtwork = false)
        assertNotNull(okMeta)
        assertEquals(1, unlockCount)
        assertTrue(observedPostCookies.last().contains("PHPSESSID=php_sess_verified"))
        assertTrue(observedPostCookies.last().contains("t_hash_t=tok111::h222::1799999999::ni::m"))
    }

    @Test
    fun `single-item Invalid User keeps valid session when mobile home probe confirms no addhash gate`() = runBlocking {
        OttMirrorClient.seedSessionForTest("https://net89.cc", "tok111::h222::1799999999::ni::m")
        OttMirrorClient.baseUrlOverrideForTest = "https://net89.cc"
        OttMirrorClient.handshakePollIntervalMsForTest = 1L
        OttMirrorClient.handshakeMaxWaitMsForTest = 500L

        var verifyCalls = 0
        var homeProbes = 0

        OttMirrorClient.transportOverrideForTest = object : OttMirrorClient.HttpTransport {
            override suspend fun execute(request: OttMirrorClient.HttpRequestSpec): OttMirrorClient.HttpResponseSpec {
                return when {
                    request.url.contains("post.php?id=bad1") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        """{"error":"Invalid User"}"""
                    )
                    request.url.contains("/mobile/home") -> {
                        homeProbes++
                        OttMirrorClient.HttpResponseSpec(200, request.url, emptyMap(), "<html><body>Active session catalog</body></html>")
                    }
                    request.url.contains("verify2.php") -> {
                        verifyCalls++
                        OttMirrorClient.HttpResponseSpec(200, request.url, emptyMap(), """{"statusup":"All Done"}""")
                    }
                    request.url.contains("post.php?id=good1") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        """{"status":"y","title":"Still Valid Title","year":"2026","type":"m"}"""
                    )
                    else -> OttMirrorClient.HttpResponseSpec(404, request.url, emptyMap(), "")
                }
            }
        }

        // Foreground single-item failure probes /mobile/home (which is still authenticated) -> zero verify2 handshake
        OttMirrorClient.getMeta(OttMirrorClient.OttProvider.PRIME, "bad1|pv|", allowWafPrompt = true, resolveTmdbArtwork = false)
        assertEquals(1, homeProbes)
        assertEquals(0, verifyCalls)

        // Subsequent item works immediately with the preserved token
        val goodMeta = OttMirrorClient.getMeta(OttMirrorClient.OttProvider.NETFLIX, "good1|nf|", allowWafPrompt = true, resolveTmdbArtwork = false)
        assertNotNull(goodMeta)
        assertEquals("Still Valid Title", goodMeta?.title)
        assertEquals(0, verifyCalls)
    }

    @Test
    fun `buildInstantTmdbFallbackMeta builds rich Details payload without requiring active OTT session`() = runBlocking {
        OttMirrorClient.tmdbArtworkLookupOverrideForTest = { _, _, _ ->
            OttMirrorClient.TmdbArtworkMatch(909, "https://tmdb.test/ed_poster.jpg", "https://tmdb.test/ed_bg.jpg")
        }
        OttMirrorClient.tmdbLogoLookupOverrideForTest = { id, _ ->
            if (id == 909) "https://image.tmdb.org/t/p/w500/ed_logo.png" else null
        }
        // Dummy hash check too
        assertEquals(null, OttMirrorClient.usableSessionToken("1e004325b9ede3cb0e3a563eff057331"))

        val fallback = OttMirrorClient.buildInstantTmdbFallbackMeta(
            provider = OttMirrorClient.OttProvider.NETFLIX,
            postLink = "mv909|nf|Evil+Dead+Burn",
            titleHint = "Evil Dead Burn"
        )
        assertNotNull(fallback)
        assertEquals("Evil Dead Burn", fallback?.title)
        assertEquals("https://tmdb.test/ed_poster.jpg", fallback?.posterUrl)
        assertEquals("https://tmdb.test/ed_bg.jpg", fallback?.backdropUrl)
        assertEquals("https://image.tmdb.org/t/p/w500/ed_logo.png", fallback?.logoUrl)
        assertEquals(909, fallback?.tmdbId)
        assertEquals("mv909|nf|Evil+Dead+Burn", fallback?.link)
        assertEquals(1, fallback?.linkList?.size)
        assertTrue(fallback?.linkList?.firstOrNull()?.directLinks?.firstOrNull()?.link?.startsWith("mv909||") == true)

        // Blank title hint still returns usable fallback instead of keeping Details skeleton spinning
        val minimalFallback = OttMirrorClient.buildInstantTmdbFallbackMeta(
            provider = OttMirrorClient.OttProvider.PRIME,
            postLink = "pv123|pv|",
            titleHint = ""
        )
        assertNotNull(minimalFallback)
        assertEquals("Prime Video", minimalFallback?.title)
        assertEquals(1, minimalFallback?.linkList?.size)
    }

    @Test
    fun `getStreams uses instant NewTV fallback instead of blocking 35s on handshake when playlist is stale`() = runBlocking {
        OttMirrorClient.seedSessionForTest("https://net89.cc", "tok111::h222::1799999999::ni::m")
        OttMirrorClient.baseUrlOverrideForTest = "https://net89.cc"
        OttMirrorClient.handshakePollIntervalMsForTest = 1L
        OttMirrorClient.handshakeMaxWaitMsForTest = 500L

        var verifyCalls = 0
        OttMirrorClient.transportOverrideForTest = object : OttMirrorClient.HttpTransport {
            override suspend fun execute(request: OttMirrorClient.HttpRequestSpec): OttMirrorClient.HttpResponseSpec {
                return when {
                    request.url.contains("/mobile/playlist.php") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        """[{"sources":[{"file":"/mobile/hls/77.m3u8?in=unknown::ni","label":"Auto"}]}]"""
                    )
                    request.url.contains("/newtv/player.php") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        """{"status":"ok","video_link":"https://cdn.test/master.m3u8","referer":"https://net89.cc/"}"""
                    )
                    request.url == "https://cdn.test/master.m3u8" -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        "#EXTM3U\nhttps://cdn.test/1080p.m3u8\nhttps://cdn.test/720p.m3u8"
                    )
                    request.url.contains("verify2.php") -> {
                        verifyCalls++
                        OttMirrorClient.HttpResponseSpec(200, request.url, emptyMap(), """{"statusup":"All Done"}""")
                    }
                    else -> OttMirrorClient.HttpResponseSpec(404, request.url, emptyMap(), "")
                }
            }
        }

        val streams = OttMirrorClient.getStreams(OttMirrorClient.OttProvider.NETFLIX, "77||Movie", "Movie")
        assertEquals(0, verifyCalls)
        assertEquals(2, streams.size)
        assertEquals("1080p", streams.first().qualityBadge)
    }

    @Test
    fun `network timeout during home probe does not wipe working session token`() = runBlocking {
        OttMirrorClient.seedSessionForTest("https://net89.cc", "tok111::h222::1799999999::ni::m")
        OttMirrorClient.baseUrlOverrideForTest = "https://net89.cc"

        var unlockCalls = 0
        OttMirrorClient.transportOverrideForTest = object : OttMirrorClient.HttpTransport {
            override suspend fun execute(request: OttMirrorClient.HttpRequestSpec): OttMirrorClient.HttpResponseSpec {
                return when {
                    request.url.contains("post.php?id=err1") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        """{"error":"Invalid User"}"""
                    )
                    request.url.contains("/mobile/home") -> throw java.net.SocketTimeoutException("probe timeout")
                    request.url.contains("verify2.php") -> {
                        unlockCalls++
                        OttMirrorClient.HttpResponseSpec(200, request.url, emptyMap(), """{"statusup":"All Done"}""")
                    }
                    request.url.contains("post.php?id=ok2") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        """{"status":"y","title":"Preserved After Timeout","year":"2026","type":"m"}"""
                    )
                    else -> OttMirrorClient.HttpResponseSpec(404, request.url, emptyMap(), "")
                }
            }
        }

        OttMirrorClient.getMeta(OttMirrorClient.OttProvider.NETFLIX, "err1||", allowWafPrompt = true, resolveTmdbArtwork = false)
        assertEquals(0, unlockCalls)

        val ok = OttMirrorClient.getMeta(OttMirrorClient.OttProvider.NETFLIX, "ok2||", allowWafPrompt = true, resolveTmdbArtwork = false)
        assertNotNull(ok)
        assertEquals("Preserved After Timeout", ok?.title)
        assertEquals(0, unlockCalls)
    }

    @Test
    fun `getStreams returns within maxHandshakeWaitMs while background unlock finishes silently`() = runBlocking {
        OttMirrorClient.baseUrlOverrideForTest = "https://net89.cc"
        OttMirrorClient.handshakePollIntervalMsForTest = 10L
        OttMirrorClient.handshakeMaxWaitMsForTest = 1_500L

        val backgroundUnlockFinished = kotlinx.coroutines.CompletableDeferred<Unit>()
        var verifyPolls = 0
        OttMirrorClient.transportOverrideForTest = object : OttMirrorClient.HttpTransport {
            override suspend fun execute(request: OttMirrorClient.HttpRequestSpec): OttMirrorClient.HttpResponseSpec {
                return when {
                    request.url.contains("/mobile/home") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        mapOf("Set-Cookie" to listOf("PHPSESSID=abc123; path=/")),
                        """<div data-addhash="hash_slow_123"></div>"""
                    )
                    request.url.contains("verify2.php") -> {
                        verifyPolls++
                        kotlinx.coroutines.delay(350L)
                        backgroundUnlockFinished.complete(Unit)
                        OttMirrorClient.HttpResponseSpec(
                            200,
                            request.url,
                            mapOf("Set-Cookie" to listOf("t_hash_t=tok_bg_ready::h::1799999999::ni::m; path=/")),
                            """{"statusup":"All Done"}"""
                        )
                    }
                    request.url.contains("/newtv/player.php") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        """{"status":"otp","video_link":"https://tv.imgcdn.kim/newtv/hls/nf/999.m3u8"}"""
                    )
                    request.url.contains("/mobile/playlist.php") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        """[{"sources":[{"file":"https://cdn.test/999/1080p.m3u8","label":"Full HD"}]}]"""
                    )
                    request.url.contains("cdn.test/999") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        "#EXTM3U\n#EXTINF:10,\nseg0.ts"
                    )
                    else -> OttMirrorClient.HttpResponseSpec(404, request.url, emptyMap(), "")
                }
            }
        }

        val elapsedMs = kotlin.system.measureTimeMillis {
            val fastFail = OttMirrorClient.getStreams(
                provider = OttMirrorClient.OttProvider.NETFLIX,
                link = "999|nf|Spider-Man",
                fallbackTitle = "Spider-Man",
                allowWafPrompt = true,
                maxHandshakeWaitMs = 100L
            )
            assertTrue(fastFail.isEmpty())
        }
        // Did not block waiting for the slow handshake + newtv poll
        assertTrue("Expected quick timeout bail-out, took ${elapsedMs}ms", elapsedMs < 3_000L)

        // Wait cleanly for the background keepAliveScope handshake to finish uninterrupted
        kotlinx.coroutines.withTimeout(3_000L) {
            backgroundUnlockFinished.await()
        }
        // Give token persistence a tiny tick after verify2.php returns
        kotlinx.coroutines.delay(50L)

        val readyStreams = OttMirrorClient.getStreams(
            provider = OttMirrorClient.OttProvider.NETFLIX,
            link = "999|nf|Spider-Man",
            fallbackTitle = "Spider-Man",
            allowWafPrompt = true,
            maxHandshakeWaitMs = 500L
        )
        assertEquals(1, readyStreams.size)
        assertEquals(1, verifyPolls)
        val cookieHeader = readyStreams.first().headers["Cookie"].orEmpty()
        assertTrue(cookieHeader.contains("t_hash_t=tok_bg_ready"))
        assertTrue(cookieHeader.contains("PHPSESSID=abc123"))
        assertTrue(cookieHeader.contains("hd=on"))
        assertEquals(cookieHeader, readyStreams.first().cookie)
    }

    @Test
    fun `isUnplayableManifestBody detects audio-only 1080p manifests without video streams`() {
        val audioOnlyManifest = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aac",LANGUAGE="eng",NAME="2. English",URI="https://cdn.example/a/1/1.m3u8"
        """.trimIndent()
        assertTrue(OttMirrorClient.isUnplayableManifestBody(audioOnlyManifest))

        val fullHdManifest = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aac",LANGUAGE="eng",NAME="2. English",URI="https://cdn.example/a/1/1.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=1000002,AUDIO="aac",RESOLUTION=1920x1080
            https://cdn.example/1080p/1080p.m3u8
        """.trimIndent()
        assertFalse(OttMirrorClient.isUnplayableManifestBody(fullHdManifest))
    }

    @Test
    fun `getBaseUrl defaults to net90 and discovery ignores dead domains before healthy ones`() = runBlocking {
        var requestedUrls = mutableListOf<String>()
        OttMirrorClient.transportOverrideForTest = object : OttMirrorClient.HttpTransport {
            override suspend fun execute(request: OttMirrorClient.HttpRequestSpec): OttMirrorClient.HttpResponseSpec {
                requestedUrls.add(request.url)
                return if (request.url.startsWith("https://mobidetect.cc/check.php")) {
                    OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        """{"token_hash":"aHR0cHM6Ly9uZXQ5MC5jYy9tb2JpbGUvaG9tZT9hcHA9MQ=="}"""
                    )
                } else {
                    OttMirrorClient.HttpResponseSpec(404, request.url, emptyMap(), "")
                }
            }
        }

        val resolved = OttMirrorClient.getBaseUrl(forceRefresh = true)
        assertEquals("https://net90.cc", resolved)
        assertEquals(listOf("https://mobidetect.cc/check.php"), requestedUrls)

        OttMirrorClient.resetForTest()
        OttMirrorClient.transportOverrideForTest = object : OttMirrorClient.HttpTransport {
            override suspend fun execute(request: OttMirrorClient.HttpRequestSpec): OttMirrorClient.HttpResponseSpec {
                return OttMirrorClient.HttpResponseSpec(503, request.url, emptyMap(), "")
            }
        }
        val fallbackResolved = OttMirrorClient.getBaseUrl(forceRefresh = true)
        assertEquals("https://net90.cc", fallbackResolved)
    }

    @Test
    fun `unlockMobileSession recovers quickly when userver is gated and allowWafPrompt is false`() = runBlocking {
        OttMirrorClient.baseUrlOverrideForTest = "https://net90.cc"
        OttMirrorClient.handshakePollIntervalMsForTest = 5L
        OttMirrorClient.handshakeMaxWaitMsForTest = 200L

        OttMirrorClient.transportOverrideForTest = object : OttMirrorClient.HttpTransport {
            override suspend fun execute(request: OttMirrorClient.HttpRequestSpec): OttMirrorClient.HttpResponseSpec {
                return when {
                    request.url.contains("/mobile/home") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        """<body data-addhash="hash999"></body>"""
                    )
                    request.url.startsWith("https://userver.net90.cc/") -> OttMirrorClient.HttpResponseSpec(
                        403,
                        request.url,
                        mapOf("server" to listOf("cloudflare")),
                        "<title>Just a moment...</title>"
                    )
                    else -> OttMirrorClient.HttpResponseSpec(404, request.url, emptyMap(), "")
                }
            }
        }

        val token = OttMirrorClient.ensureSessionToken(forceRefresh = false, allowWafPrompt = false, maxWaitMs = 2_000L)
        assertEquals(null, token)
    }

    @Test
    fun `secondary PRIME surface empty html with addhash does not wipe live global session token when NETFLIX probe is healthy`() = runBlocking {
        OttMirrorClient.seedSessionForTest("https://net90.cc", "tok_live_keep::h::1799999999::ni::m")
        OttMirrorClient.baseUrlOverrideForTest = "https://net90.cc"

        var verifyCalls = 0
        OttMirrorClient.transportOverrideForTest = object : OttMirrorClient.HttpTransport {
            override suspend fun execute(request: OttMirrorClient.HttpRequestSpec): OttMirrorClient.HttpResponseSpec {
                val cookie = request.headers["Cookie"].orEmpty()
                return when {
                    request.url.contains("verify2.php") -> {
                        verifyCalls++
                        OttMirrorClient.HttpResponseSpec(200, request.url, emptyMap(), """{"statusup":"Waiting for your ads click."}""")
                    }
                    request.url.contains("/mobile/home") && cookie.contains("ott=pv") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        """<body data-addhash="temp_pv_gate"></body>"""
                    )
                    request.url.contains("/mobile/home") && cookie.contains("ott=nf") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        """<h2>Trending Now</h2><a data-post="70131314"><img data-src="https://imgcdn.kim/nf/v/341/70131314.jpg"/></a>"""
                    )
                    request.url.contains("/mobile/playlist.php") && cookie.contains("t_hash_t=tok_live_keep") -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        """[{"sources":[{"file":"https://cdn.test/live/1080p.m3u8","label":"Full HD"}]}]"""
                    )
                    request.url == "https://cdn.test/live/1080p.m3u8" -> OttMirrorClient.HttpResponseSpec(
                        200,
                        request.url,
                        emptyMap(),
                        "#EXTM3U\n#EXTINF:10,\nseg0.ts"
                    )
                    else -> OttMirrorClient.HttpResponseSpec(404, request.url, emptyMap(), "")
                }
            }
        }

        val pvRows = OttMirrorClient.fetchSurfaceTrays(OttMirrorClient.OttProvider.PRIME, forceRefresh = true, resolveTitlesLimit = 0, allowWafPrompt = false)
        assertTrue(pvRows.isEmpty())
        assertEquals(0, verifyCalls)

        // Global session token remains intact for playback
        val streams = OttMirrorClient.getStreams(OttMirrorClient.OttProvider.NETFLIX, "70131314|nf|Inception", "Inception")
        assertEquals(1, streams.size)
        assertEquals("https://cdn.test/live/1080p.m3u8", streams.first().url)
    }
}
