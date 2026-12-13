package com.oam.zenithmovies.data.provider

import com.google.gson.JsonParser
import com.oam.zenithmovies.data.provider.vega.VegaProviderRepository
import com.oam.zenithmovies.data.repository.CatalogProviderInfo
import com.oam.zenithmovies.data.repository.CatalogProviderManager
import com.oam.zenithmovies.streaming.model.StreamMediaType
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CatalogProviderModeTest {

    @Before
    fun setUp() {
        CatalogProviderManager.resetForTest()
        VegaProviderRepository.resetForTest()
    }

    @After
    fun tearDown() {
        CatalogProviderManager.resetForTest()
        VegaProviderRepository.resetForTest()
    }

    @Test
    fun parseManifestFiltersDisabledAndManagesSelectionState() {
        val manifestJson = """
            [
              {"display_name":"VMovies","value":"vega","version":"2.52","icon":"https://example.com/vega.png","type":"global","disabled":false},
              {"display_name":"MultiMovies","value":"multi","version":"1.5","icon":"","type":"global","disabled":true},
              {"display_name":"NetflixMirror","value":"netflixMirror","version":"2.13","icon":"https://example.com/nf.webp","type":"global","disabled":false},
              {"display_name":"PrimeMirror","value":"primeMirror","version":"2.12","icon":"","type":"global","disabled":false}
            ]
        """.trimIndent()

        val parsed = CatalogProviderManager.parseManifestJson(manifestJson)
        assertEquals(3, parsed.size)
        assertEquals(listOf("vega", "netflixMirror", "primeMirror"), parsed.map { it.value })

        CatalogProviderManager.resetForTest(providers = parsed, selectedId = CatalogProviderManager.ALL_DEFAULT)
        assertEquals(CatalogProviderManager.ALL_DEFAULT, CatalogProviderManager.getSelectedProviderId())
        assertFalse(CatalogProviderManager.isSingleProviderMode())

        CatalogProviderManager.selectProvider("netflixMirror")
        assertEquals("netflixMirror", CatalogProviderManager.getSelectedProviderId())
        assertTrue(CatalogProviderManager.isSingleProviderMode())
        assertEquals("NetflixMirror", CatalogProviderManager.getSelectedProviderDisplayName())

        // Unknown provider safely falls back to ALL_DEFAULT
        CatalogProviderManager.selectProvider("nonExistentProvider")
        assertEquals(CatalogProviderManager.ALL_DEFAULT, CatalogProviderManager.getSelectedProviderId())
        assertFalse(CatalogProviderManager.isSingleProviderMode())
    }

    @Test
    fun bundledAssetsContainAllEnabledVegaProviders() {
        val manifestFile = java.io.File("src/main/assets/vega-providers/manifest.json")
        val runtimeFile = java.io.File("src/main/assets/vega-providers/sandbox_runtime.js")
        val urlsFile = java.io.File("src/main/assets/vega-providers/urls.json")
        assertTrue("Expected bundled manifest.json in assets", manifestFile.isFile)
        assertTrue("Expected bundled sandbox_runtime.js in assets", runtimeFile.isFile && runtimeFile.length() > 100_000)
        assertTrue("Expected bundled urls.json in assets", urlsFile.isFile)

        val providers = CatalogProviderManager.parseManifestJson(manifestFile.readText())
        assertTrue("Expected >= 40 enabled Vega providers, got ${providers.size}", providers.size >= 40)
        val expectedIds = listOf("vega", "movieBoxWeb", "netflixMirror", "primeMirror", "disneyMirror", "hdhub4u", "mod")
        for (id in expectedIds) {
            assertTrue("Missing bundled provider '$id'", providers.any { it.value == id })
            assertTrue(
                "Missing stream.js for '$id'",
                java.io.File("src/main/assets/vega-providers/modules/$id/stream.js").isFile
            )
            assertTrue(
                "Missing posts.js for '$id'",
                java.io.File("src/main/assets/vega-providers/modules/$id/posts.js").isFile
            )
            assertTrue(
                "Missing catalog.js for '$id'",
                java.io.File("src/main/assets/vega-providers/modules/$id/catalog.js").isFile
            )
        }
    }

    @Test
    fun vegaRepositoryParsesCatalogPostsMetaEpisodesAndStreams() = runBlocking {
        CatalogProviderManager.resetForTest(
            providers = listOf(CatalogProviderInfo(value = "netflixMirror", displayName = "NetflixMirror")),
            selectedId = "netflixMirror"
        )

        VegaProviderRepository.sandboxInvokerOverrideForTest = { providerId, moduleName, exportName, args ->
            assertEquals("netflixMirror", providerId)
            when (moduleName) {
                "catalog" -> JsonParser.parseString(
                    """{
                      "catalog":[{"title":"Only on Netflix","filter":"Only on Netflix"}],
                      "genres":[{"title":"Action","filter":"Action"}]
                    }"""
                )
                "posts" -> when (exportName) {
                    "getPosts" -> JsonParser.parseString(
                        """[{"title":"Stranger Things","link":"80057281||Stranger%20Things","image":"//img.example/st.jpg","tag":"9.0★"}]"""
                    )
                    "getSearchPosts" -> {
                        val q = args["searchQuery"]?.toString().orEmpty()
                        if (q.contains("Avengers", ignoreCase = true)) {
                            // Strictly absent from this provider
                            JsonParser.parseString("[]")
                        } else {
                            JsonParser.parseString(
                                """[{"title":"Stranger Things","link":"80057281||Stranger%20Things","image":"https://img.example/st.jpg"}]"""
                            )
                        }
                    }
                    else -> JsonParser.parseString("[]")
                }
                "meta" -> JsonParser.parseString(
                    """{
                      "title":"Stranger Things",
                      "image":"https://img.example/st.jpg",
                      "synopsis":"Supernatural mystery in Hawkins.",
                      "type":"series",
                      "tags":["Sci-Fi","Drama"],
                      "cast":["Millie Bobby Brown"],
                      "rating":"8.7",
                      "linkList":[{"title":"Season 1","episodesLink":"ep_s1"}]
                    }"""
                )
                "episodes" -> JsonParser.parseString(
                    """[{"id":"ep1","title":"Chapter One","link":"ep1_stream|s1e1","description":"Will vanishes.","image":"https://img.example/ep1.jpg"}]"""
                )
                "stream" -> JsonParser.parseString(
                    """[{
                      "server":"Netflix",
                      "link":"https://cdn.example/st_s1e1.m3u8",
                      "type":"m3u8",
                      "quality":"1080",
                      "headers":{"Cookie":"t_hash=abc","Referer":"https://net89.cc/"},
                      "subtitles":[{"title":"English","language":"en","type":"text/vtt","uri":"//subs.example/en.vtt"}]
                    }]"""
                )
                else -> error("Unexpected module $moduleName")
            }
        }

        val (catalog, genres) = VegaProviderRepository.getCatalogAndGenres("netflixMirror")
        assertEquals(1, catalog.size)
        assertEquals("Only on Netflix", catalog.first().title)
        assertEquals(1, genres.size)

        val posts = VegaProviderRepository.getPosts("netflixMirror", "Only on Netflix", 1)
        assertEquals(1, posts.size)
        assertEquals("https://img.example/st.jpg", posts.first().imageUrl)

        val absentSearch = VegaProviderRepository.searchPosts("netflixMirror", "Avengers Endgame", 1)
        assertTrue("Unavailable title on provider must yield 0 results", absentSearch.isEmpty())

        val meta = VegaProviderRepository.getMeta("netflixMirror", "80057281||Stranger%20Things")
        assertNotNull(meta)
        assertTrue(meta!!.isTv)
        assertEquals("8.7", meta.rating)
        assertEquals(1, meta.linkList.size)

        val episodes = VegaProviderRepository.getEpisodes("netflixMirror", meta.linkList.first().episodesLink)
        assertEquals(1, episodes.size)
        assertEquals("Chapter One", episodes.first().title)

        val streams = VegaProviderRepository.getStreams("netflixMirror", episodes.first().link, "series", meta.title)
        assertEquals(1, streams.size)
        val s = streams.first()
        assertEquals("netflixMirror", s.providerId)
        assertEquals("NetflixMirror", s.providerName)
        assertEquals(StreamMediaType.HLS, s.mediaType)
        assertEquals("1080p", s.qualityBadge)
        assertEquals("t_hash=abc", s.headers["Cookie"])
        assertEquals(1, s.subtitles.size)
        assertEquals("https://subs.example/en.vtt", s.subtitles.first().url)
    }
}
