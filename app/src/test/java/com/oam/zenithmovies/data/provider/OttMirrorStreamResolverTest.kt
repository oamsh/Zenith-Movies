package com.oam.zenithmovies.data.provider

import com.google.gson.JsonParser
import com.oam.zenithmovies.data.provider.vega.VegaEpisode
import com.oam.zenithmovies.data.provider.vega.VegaLinkGroup
import com.oam.zenithmovies.data.provider.vega.VegaPost
import com.oam.zenithmovies.data.provider.vega.VegaProviderRepository
import com.oam.zenithmovies.data.repository.StreamingSourceMode
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class OttMirrorStreamResolverTest {

    @After
    fun tearDown() {
        VegaProviderRepository.resetForTest()
        OttMirrorStreamResolver.resetForTest()
        StreamCacheManager.clear()
        MultiProviderResolver.streamingSourceModeOverrideForTest = null
        MultiProviderResolver.autoFallbackToOttOverrideForTest = null
        MultiProviderResolver.primaryExtractorOverrideForTest = null
        MultiProviderResolver.enabledProviderOrderOverrideForTest = null
        MultiProviderResolver.metadataResolverOverrideForTest = null
        MultiProviderResolver.clearAllEmbedProbeStateForTest()
    }

    @Test
    fun `StreamingSourceMode fromId resolves defaults and ott mirrors safely`() {
        assertEquals(StreamingSourceMode.MULTI_CLOUD, StreamingSourceMode.fromId(null))
        assertEquals(StreamingSourceMode.MULTI_CLOUD, StreamingSourceMode.fromId("unknown_mode"))
        assertEquals(StreamingSourceMode.MULTI_CLOUD, StreamingSourceMode.fromId("multi_cloud"))
        assertEquals(StreamingSourceMode.OTT_MIRRORS, StreamingSourceMode.fromId("OTT_MIRRORS"))
    }

    @Test
    fun `selectMatchingPosts filters conflicting year sequels and trailers`() {
        val candidates = listOf(
            VegaPost(title = "Bodyguard (Official Trailer)", link = "t1", imageUrl = "", providerId = "netflixMirror", tag = "2011"),
            VegaPost(title = "Bodyguard", link = "m2020", imageUrl = "", providerId = "netflixMirror", tag = "2020"),
            VegaPost(title = "Bodyguard 2", link = "m_seq", imageUrl = "", providerId = "netflixMirror", tag = "2011"),
            VegaPost(title = "Bodyguard", link = "m2011", imageUrl = "", providerId = "netflixMirror", tag = "2011")
        )

        val matched = OttMirrorStreamResolver.selectMatchingPosts(
            posts = candidates,
            expectedTitle = "Bodyguard",
            expectedYear = "2011",
            isTv = false
        )

        assertEquals(listOf("m2011"), matched.map { it.link })
    }

    @Test
    fun `selectSeasonGroup and selectEpisode resolve exact TV season and episode`() {
        val groups = listOf(
            VegaLinkGroup(title = "Season 1", episodesLink = "ep_s1"),
            VegaLinkGroup(title = "Season 2", episodesLink = "ep_s2")
        )
        val matchedSeason = OttMirrorStreamResolver.selectSeasonGroup(groups, targetSeason = 2)
        assertNotNull(matchedSeason)
        assertEquals("ep_s2", matchedSeason!!.episodesLink)

        val missingSeason = OttMirrorStreamResolver.selectSeasonGroup(groups, targetSeason = 3)
        assertNull(missingSeason)

        val episodes = listOf(
            VegaEpisode(id = "e1", title = "Episode 1: Pilot", link = "101|nf|Dark|2|1"),
            VegaEpisode(id = "e4", title = "Episode 4: Revelations", link = "104|nf|Dark|2|4")
        )
        val matchedEp = OttMirrorStreamResolver.selectEpisode(episodes, targetSeason = 2, targetEpisode = 4)
        assertNotNull(matchedEp)
        assertEquals("104|nf|Dark|2|4", matchedEp!!.link)

        val missingEp = OttMirrorStreamResolver.selectEpisode(episodes, targetSeason = 2, targetEpisode = 9)
        assertNull(missingEp)
    }

    @Test
    fun `extractStreams resolves movie HLS streams with subtitles from OTT mirrors in parallel`() = runBlocking {
        VegaProviderRepository.sandboxInvokerOverrideForTest = { providerId, moduleName, _, args ->
            when (providerId to moduleName) {
                "netflixMirror" to "posts" -> JsonParser.parseString(
                    """[{"title":"Inception","link":"800|nf|Inception","image":"","tag":"2010"}]"""
                )
                "netflixMirror" to "meta" -> JsonParser.parseString(
                    """
                    {
                      "title":"Inception",
                      "type":"movie",
                      "tags":["2010","Sci-Fi"],
                      "linkList":[
                        {"title":"Movie","directLinks":[{"title":"Play Movie","link":"800|nf|Inception","type":"movie"}]}
                      ]
                    }
                    """.trimIndent()
                )
                "netflixMirror" to "stream" -> JsonParser.parseString(
                    """
                    [
                      {
                        "server":"Netflix Full HD",
                        "link":"https://cdn.ottmirror.example/hls/800_1080p.m3u8",
                        "type":"m3u8",
                        "quality":"1080",
                        "headers":{"Referer":"https://net89.cc/home"},
                        "subtitles":[{"title":"English","language":"en","type":"text/vtt","uri":"https://cdn.ottmirror.example/subs/800_en.vtt"}]
                      }
                    ]
                    """.trimIndent()
                )
                "primeMirror" to "posts" -> JsonParser.parseString("[]")
                "disneyMirror" to "posts" -> JsonParser.parseString("[]")
                else -> JsonParser.parseString("[]")
            }
        }

        val emitted = mutableListOf<StreamItem>()
        val result = OttMirrorStreamResolver.extractStreams(
            title = "Inception",
            year = "2010",
            isTv = false,
            season = 1,
            episode = 1,
            onStreamFound = { emitted.add(it) }
        )

        assertEquals(1, result.size)
        val item = result.first()
        assertEquals("netflixMirror", item.providerId)
        assertEquals("Netflix Mirror", item.providerName)
        assertEquals(StreamMediaType.HLS, item.mediaType)
        assertEquals("1080p", item.qualityBadge)
        assertEquals("https://net89.cc/home", item.headers["Referer"])
        assertEquals(1, item.subtitles.size)
        assertEquals("en", item.subtitles.first().language)
        assertEquals(1, emitted.size)
    }

    @Test
    fun `extractStreams resolves TV series season and episode streams from Prime Mirror`() = runBlocking {
        VegaProviderRepository.sandboxInvokerOverrideForTest = { providerId, moduleName, _, args ->
            when (providerId to moduleName) {
                "primeMirror" to "posts" -> JsonParser.parseString(
                    """[{"title":"Fallout","link":"show10|pv|Fallout","image":"","tag":"2024"}]"""
                )
                "primeMirror" to "meta" -> JsonParser.parseString(
                    """
                    {
                      "title":"Fallout",
                      "type":"series",
                      "tags":["2024","Action"],
                      "linkList":[
                        {"title":"Season 1","episodesLink":"s1_id|pv|Fallout"},
                        {"title":"Season 2","episodesLink":"s2_id|pv|Fallout"}
                      ]
                    }
                    """.trimIndent()
                )
                "primeMirror" to "episodes" -> {
                    val url = args["url"] as? String ?: ""
                    if (url.startsWith("s2_id")) {
                        JsonParser.parseString(
                            """
                            [
                              {"id":"ep201","title":"Episode 1","link":"ep201|pv|Fallout|2|1"},
                              {"id":"ep203","title":"Episode 3","link":"ep203|pv|Fallout|2|3"}
                            ]
                            """.trimIndent()
                        )
                    } else {
                        JsonParser.parseString("[]")
                    }
                }
                "primeMirror" to "stream" -> {
                    val epLink = args["link"] as? String ?: ""
                    assertTrue(epLink.startsWith("ep203"))
                    JsonParser.parseString(
                        """[{"server":"Prime Video Mid HD","link":"https://cdn.ottmirror.example/pv/ep203_720p.m3u8","type":"m3u8","quality":"720"}]"""
                    )
                }
                else -> JsonParser.parseString("[]")
            }
        }

        val result = OttMirrorStreamResolver.extractStreams(
            title = "Fallout",
            year = "2024",
            isTv = true,
            season = 2,
            episode = 3,
            onStreamFound = {}
        )

        assertEquals(1, result.size)
        assertEquals("primeMirror", result.first().providerId)
        assertEquals("Prime Mirror", result.first().providerName)
        assertEquals("720p", result.first().qualityBadge)
    }

    @Test
    fun `MultiProviderResolver routes exclusively to OTT Mirrors when mode is OTT_MIRRORS`() = runBlocking {
        val cloudCallCount = AtomicInteger(0)
        MultiProviderResolver.streamingSourceModeOverrideForTest = StreamingSourceMode.OTT_MIRRORS
        MultiProviderResolver.enabledProviderOrderOverrideForTest = listOf("vegamovies")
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
        MultiProviderResolver.primaryExtractorOverrideForTest = { _, _, _, _, _, _, _ ->
            cloudCallCount.incrementAndGet()
            emptyList()
        }
        VegaProviderRepository.sandboxInvokerOverrideForTest = { providerId, moduleName, _, _ ->
            if (providerId == "netflixMirror") {
                when (moduleName) {
                    "posts" -> JsonParser.parseString("""[{"title":"Inception","link":"800|nf|Inception","image":"","tag":"2010"}]""")
                    "meta" -> JsonParser.parseString("""{"title":"Inception","type":"movie","tags":["2010"],"linkList":[{"title":"Movie","directLinks":[{"title":"Play","link":"800|nf|Inception","type":"movie"}]}]}""")
                    "stream" -> JsonParser.parseString("""[{"server":"Netflix HLS","link":"https://cdn.ottmirror.example/800.m3u8","type":"m3u8","quality":"1080"}]""")
                    else -> JsonParser.parseString("[]")
                }
            } else {
                JsonParser.parseString("[]")
            }
        }

        var firstDelivered: StreamItem? = null
        val streams = MultiProviderResolver.resolveAllStreams(
            tmdbId = 27205,
            initialTitle = "Inception",
            isTv = false,
            season = 1,
            episode = 1,
            imdbId = "tt1375666",
            releaseYear = "2010",
            onFirstStream = { firstDelivered = it },
            onStreamsUpdated = {}
        )

        assertEquals(0, cloudCallCount.get())
        assertEquals(1, streams.size)
        assertEquals("netflixMirror", streams.first().providerId)
        assertNotNull(firstDelivered)
    }

    @Test
    fun `MultiProviderResolver in MULTI_CLOUD falls back to OTT Mirrors only when autoFallback is enabled`() = runBlocking {
        MultiProviderResolver.streamingSourceModeOverrideForTest = StreamingSourceMode.MULTI_CLOUD
        MultiProviderResolver.enabledProviderOrderOverrideForTest = listOf("vegamovies")
        MultiProviderResolver.primaryExtractorOverrideForTest = { _, _, _, _, _, _, _ -> emptyList() }
        VegaProviderRepository.sandboxInvokerOverrideForTest = { providerId, moduleName, _, _ ->
            if (providerId == "disneyMirror") {
                when (moduleName) {
                    "posts" -> JsonParser.parseString("""[{"title":"Andor","link":"and1|hs|Andor","image":"","tag":"2022"}]""")
                    "meta" -> JsonParser.parseString("""{"title":"Andor","type":"series","tags":["2022"],"linkList":[{"title":"Season 1","episodesLink":"s1|hs|Andor"}]}""")
                    "episodes" -> JsonParser.parseString("""[{"id":"e1","title":"Episode 1","link":"e1|hs|Andor|1|1"}]""")
                    "stream" -> JsonParser.parseString("""[{"server":"Disney+ HLS","link":"https://cdn.ottmirror.example/hs/e1.m3u8","type":"m3u8","quality":"1080"}]""")
                    else -> JsonParser.parseString("[]")
                }
            } else {
                JsonParser.parseString("[]")
            }
        }

        // 1. Auto-fallback OFF -> stays empty when cloud returns 0
        MultiProviderResolver.autoFallbackToOttOverrideForTest = false
        val noFallback = MultiProviderResolver.resolveAllStreams(
            tmdbId = 83867,
            initialTitle = "Andor",
            isTv = true,
            season = 1,
            episode = 1,
            imdbId = "tt9253284",
            releaseYear = "2022",
            onFirstStream = {},
            onStreamsUpdated = {}
        )
        assertTrue(noFallback.isEmpty())

        // 2. Auto-fallback ON -> seamlessly finds OTT Mirror HLS stream
        StreamCacheManager.clear()
        MultiProviderResolver.autoFallbackToOttOverrideForTest = true
        val withFallback = MultiProviderResolver.resolveAllStreams(
            tmdbId = 83867,
            initialTitle = "Andor",
            isTv = true,
            season = 1,
            episode = 1,
            imdbId = "tt9253284",
            releaseYear = "2022",
            onFirstStream = {},
            onStreamsUpdated = {}
        )
        assertEquals(1, withFallback.size)
        assertEquals("disneyMirror", withFallback.first().providerId)
        assertEquals("Disney+ Mirror", withFallback.first().providerName)
        assertFalse(withFallback.first().url.isBlank())
    }

    @Test
    fun `MultiProviderResolver bypassOttMirrorMode forces direct cloud mirrors even in OTT_MIRRORS mode`() = runBlocking {
        MultiProviderResolver.streamingSourceModeOverrideForTest = StreamingSourceMode.OTT_MIRRORS
        MultiProviderResolver.enabledProviderOrderOverrideForTest = listOf("vegamovies")
        MultiProviderResolver.metadataResolverOverrideForTest = { tmdbId, title, isTv, season, episode ->
            MultiProviderResolver.ResolvedMediaMeta(
                tmdbId = tmdbId,
                imdbId = "tt9999999",
                title = title,
                year = "2026",
                releaseDate = "2026-07-31",
                isTv = isTv,
                season = season,
                episode = episode
            )
        }
        MultiProviderResolver.primaryExtractorOverrideForTest = { _, title, _, _, _, _, onStreamFound ->
            val item = StreamItem(
                url = "https://cloud.example/spiderman_1080p.mkv",
                mediaType = StreamMediaType.PROGRESSIVE,
                title = title,
                providerId = "vegamovies",
                providerName = "VMovies",
                serverName = "CF Storage",
                qualityBadge = "1080p"
            )
            onStreamFound(item)
            listOf(item)
        }

        val resolved = MultiProviderResolver.resolveAllStreams(
            tmdbId = 999999,
            initialTitle = "Spider-Man: Brand New Day",
            isTv = false,
            season = 1,
            episode = 1,
            imdbId = "tt9999999",
            releaseYear = "2026",
            bypassOttMirrorMode = true,
            onFirstStream = {},
            onStreamsUpdated = {}
        )

        assertEquals(1, resolved.size)
        assertEquals("vegamovies", resolved.first().providerId)
        assertEquals("CF Storage", resolved.first().serverName)
    }

    @Test
    fun `MultiProviderResolver in OTT_MIRRORS falls through to cloud mirrors when OTT yields 0 fast streams`() = runBlocking {
        MultiProviderResolver.streamingSourceModeOverrideForTest = StreamingSourceMode.OTT_MIRRORS
        MultiProviderResolver.enabledProviderOrderOverrideForTest = listOf("vegamovies")
        VegaProviderRepository.sandboxInvokerOverrideForTest = { _, _, _, _ -> JsonParser.parseString("[]") }
        MultiProviderResolver.metadataResolverOverrideForTest = { tmdbId, title, isTv, season, episode ->
            MultiProviderResolver.ResolvedMediaMeta(
                tmdbId = tmdbId,
                imdbId = "tt8888888",
                title = title,
                year = "2026",
                releaseDate = "2026-01-01",
                isTv = isTv,
                season = season,
                episode = episode
            )
        }
        MultiProviderResolver.primaryExtractorOverrideForTest = { _, title, _, _, _, _, onStreamFound ->
            val item = StreamItem(
                url = "https://cloud.example/fallback.m3u8",
                mediaType = StreamMediaType.HLS,
                title = title,
                providerId = "vegamovies",
                providerName = "VMovies",
                serverName = "VMovies Cloud",
                qualityBadge = "1080p"
            )
            onStreamFound(item)
            listOf(item)
        }

        val resolved = MultiProviderResolver.resolveAllStreams(
            tmdbId = 888888,
            initialTitle = "Brand New Day",
            isTv = false,
            season = 1,
            episode = 1,
            imdbId = "tt8888888",
            releaseYear = "2026",
            onFirstStream = {},
            onStreamsUpdated = {}
        )

        assertEquals(1, resolved.size)
        assertEquals("https://cloud.example/fallback.m3u8", resolved.first().url)
    }

    @Test
    fun `MultiProviderResolver does not poison mediaMetaCache when tmdbId is -1 across different titles`() = runBlocking {
        MultiProviderResolver.streamingSourceModeOverrideForTest = StreamingSourceMode.MULTI_CLOUD
        MultiProviderResolver.enabledProviderOrderOverrideForTest = listOf("vegamovies")
        MultiProviderResolver.metadataResolverOverrideForTest = { tmdbId, title, isTv, season, episode ->
            val mappedId = if (title.contains("Inception", ignoreCase = true)) 27205 else 157336
            MultiProviderResolver.ResolvedMediaMeta(
                tmdbId = if (tmdbId > 0) tmdbId else mappedId,
                imdbId = if (mappedId == 27205) "tt1375666" else "tt0816692",
                title = title,
                year = "2010",
                releaseDate = "2010-01-01",
                isTv = isTv,
                season = season,
                episode = episode
            )
        }
        MultiProviderResolver.primaryExtractorOverrideForTest = { _, title, _, _, _, _, onStreamFound ->
            val slug = title.lowercase().replace(" ", "_")
            val item = StreamItem(
                url = "https://cloud.example/$slug.m3u8",
                mediaType = StreamMediaType.HLS,
                title = title,
                providerId = "vegamovies",
                providerName = "VMovies",
                serverName = "VMovies Cloud",
                qualityBadge = "1080p"
            )
            onStreamFound(item)
            listOf(item)
        }

        val first = MultiProviderResolver.resolveAllStreams(
            tmdbId = -1,
            initialTitle = "Inception",
            isTv = false,
            season = 1,
            episode = 1,
            onFirstStream = {},
            onStreamsUpdated = {}
        )
        val second = MultiProviderResolver.resolveAllStreams(
            tmdbId = -1,
            initialTitle = "Interstellar",
            isTv = false,
            season = 1,
            episode = 1,
            onFirstStream = {},
            onStreamsUpdated = {}
        )

        assertEquals("https://cloud.example/inception.m3u8", first.first().url)
        assertEquals("https://cloud.example/interstellar.m3u8", second.first().url)
    }
}
