package com.oam.zenithmovies.data.provider

import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress

class VegaProvidersBatch2Test {

    @Test
    fun parseDynamicUrlsExtractsBothVegaAndDriveUrls() {
        val sampleJson = """
            {
              "Vega": { "name": "vegamovies", "url": "https://vegamovies.latino/" },
              "drive": { "name": "moviesDrive", "url": "https://new5.moviesdrive.cyou/" }
            }
        """.trimIndent()

        val parsed = VegaMoviesProvider.parseDynamicUrlsJson(sampleJson)
        assertEquals("https://vegamovies.latino", parsed.vegaUrl)
        assertEquals("https://new5.moviesdrive.cyou", parsed.driveUrl)
    }

    @Test
    fun isResolvableIntermediateUrlHandlesAllSupportedCloudHostsAndPayloads() {
        assertTrue(VegaMoviesProvider.isResolvableIntermediateUrl("""{"hubcloud":"https://h.com/1","vegadrive":"https://v.com/s/1"}"""))
        assertTrue(VegaMoviesProvider.isResolvableIntermediateUrl("https://one.vegadrive.example/s/abc123"))
        assertTrue(VegaMoviesProvider.isResolvableIntermediateUrl("https://gdflix.example/file/xyz"))
        assertTrue(VegaMoviesProvider.isResolvableIntermediateUrl("https://gofile.io/d/AbC123"))
        assertTrue(VegaMoviesProvider.isResolvableIntermediateUrl("https://buzzheavier.com/f/xyz"))
        assertTrue(VegaMoviesProvider.isResolvableIntermediateUrl("https://transfer.it/t/xyz"))
        assertFalse(VegaMoviesProvider.isResolvableIntermediateUrl("https://video-downloads.googleusercontent.com/abc"))
        assertFalse(VegaMoviesProvider.isResolvableIntermediateUrl("https://cdn.example.com/movie.mkv"))
    }

    @Test
    fun extractPixelDrainOverrideFindsJsTokenRedirect() {
        val htmlWithPxl = """<script>var pxl = 'https://pixeldrain.com/u/negn6f';</script>"""
        assertEquals(
            "https://pixeldrain.com/u/negn6f",
            VegaMoviesProvider.extractPixelDrainOverride("<html></html>", htmlWithPxl)
        )
    }

    @Test
    fun gofileParserFindsNestedFileAndFlagsAuthFailure() {
        val id = GofileExtractor.extractIdFromUrl("https://gofile.io/d/XyZ987")
        assertEquals("XyZ987", id)

        val validJson = """
            {
              "status": "ok",
              "data": {
                "type": "folder",
                "children": {
                  "sub": {
                    "type": "folder",
                    "children": {
                      "file1": {
                        "type": "file",
                        "link": "https://store1.gofile.io/download/web/video.mkv"
                      }
                    }
                  }
                }
              }
            }
        """.trimIndent()
        val parsed = GofileExtractor.parseContentsJson(validJson, "tok_123")
        assertFalse(parsed.unauthorized)
        assertNotNull(parsed.result)
        assertEquals("https://store1.gofile.io/download/web/video.mkv", parsed.result!!.link)
        assertEquals("accountToken=tok_123", parsed.result!!.headers["Cookie"])
        assertEquals("https://gofile.io/", parsed.result!!.headers["Referer"])

        val authErr = GofileExtractor.parseContentsJson("""{"status":"error-auth"}""", "bad")
        assertTrue(authErr.unauthorized)
    }

    @Test
    fun transferItExtractorResolvesMegaCsDownloadUrl() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val baseUrl = "http://127.0.0.1:${server.address.port}"
        server.createContext("/cs") { exchange ->
            val body = exchange.requestBody.bufferedReader().readText()
            val responseJson = if (body.contains("\"a\":\"f\"")) {
                """[{"f":[{"h":"FILE_HANDLE_1","t":0}]}]"""
            } else {
                """[{"g":"http://cdn.mega.test/dl/node123"}]"""
            }
            val bytes = responseJson.toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val ddl = TransferItExtractor.extract(
                transferId = "TESTID",
                userAgent = "TestAgent",
                client = OkHttpClient(),
                apiBaseUrl = baseUrl
            )
            assertEquals("http://cdn.mega.test/dl/node123/video.mp4", ddl)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun vegadriveExtractorHandlesRedirectsBridgeCookieAndBuzzheavierHtmx() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val baseUrl = "http://127.0.0.1:${server.address.port}"

        // Mirror redirect -> final page with session cookie
        server.createContext("/s/share777") { ex ->
            ex.responseHeaders.add("Location", "$baseUrl/mirror/share777")
            ex.sendResponseHeaders(302, -1)
            ex.close()
        }
        server.createContext("/mirror/share777") { ex ->
            ex.responseHeaders.add("Set-Cookie", "vd_sess=xyz; Path=/")
            val bytes = "<html>VegaDrive</html>".toByteArray()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }

        // Pixeldrain endpoint via __vega_bridge
        server.createContext("/d/share777/pixeldrain") { ex ->
            assertEquals("vd_sess=xyz", ex.requestHeaders.getFirst("Cookie"))
            ex.responseHeaders.add("Location", "/__vega_bridge?t=px1")
            ex.sendResponseHeaders(302, -1)
            ex.close()
        }
        server.createContext("/__vega_bridge") { ex ->
            ex.responseHeaders.add("Location", "https://pixeldrain.com/u/pxToken99")
            ex.sendResponseHeaders(302, -1)
            ex.close()
        }

        // Buzzheavier endpoint + HTMX download flow
        server.createContext("/d/share777/buzzheavier") { ex ->
            ex.responseHeaders.add("Location", "$baseUrl/bh/file99/download")
            ex.sendResponseHeaders(302, -1)
            ex.close()
        }
        server.createContext("/bh/file99") { ex ->
            ex.responseHeaders.add("Set-Cookie", "bh=ck1; Path=/")
            val bytes = """<a class="download-btn" hx-get="/bh/file99/dl-hx">Download</a>""".toByteArray()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.createContext("/bh/file99/dl-hx") { ex ->
            assertEquals("HEAD", ex.requestMethod)
            assertEquals("true", ex.requestHeaders.getFirst("HX-Request"))
            ex.responseHeaders.add("hx-redirect", "https://edge.buzz.test/stream.mkv")
            ex.sendResponseHeaders(200, -1)
            ex.close()
        }

        // Empty responses for gofile / transferit so parallel calls return quickly
        server.createContext("/d/share777/gofile") { ex -> ex.sendResponseHeaders(404, -1); ex.close() }
        server.createContext("/d/share777/transferit") { ex -> ex.sendResponseHeaders(404, -1); ex.close() }

        server.start()
        try {
            val noRedirectClient = OkHttpClient.Builder()
                .followRedirects(false)
                .followSslRedirects(false)
                .build()
            val streams = VegadriveExtractor.extract(
                vegadriveUrl = "$baseUrl/s/share777",
                candidate = VegaMoviesProvider.VegaReleaseCandidate(
                    fullTitle = "Test Movie 1080p",
                    downloadUrl = "$baseUrl/s/share777",
                    qualityBadge = "1080p",
                    audioInfo = "Hindi",
                    sizeFormatted = "[2.1GB]"
                ),
                audioBadge = "Hindi",
                detectedLangs = listOf("hi"),
                isMulti = false,
                userAgent = "TestAgent",
                clientOverride = noRedirectClient
            )

            val byServer = streams.associateBy { it.serverName }
            assertEquals("https://pixeldrain.com/api/file/pxToken99?download", byServer["Pixeldrain"]?.url)
            assertEquals("https://edge.buzz.test/stream.mkv", byServer["Buzzheavier"]?.url)
            assertEquals("$baseUrl/bh/file99", byServer["Buzzheavier"]?.headers?.get("Referer"))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun perHostCookieIsolationPreventsCrossHostWafOverwrites() {
        VegaMoviesProvider.clearWafCookiesForTest()
        assertEquals(null, VegaMoviesProvider.resolveCookieForHost("https://vegamovies.latino/movie"))
        assertTrue(
            VegaMoviesProvider.resolveCookieForHost("https://hubcloud.foo/drive/123")?.contains("xla=s4t") == true
        )

        VegaMoviesProvider.setHostWafCookieForTest("vegamovies.latino", "cf_clearance=vega_only")
        assertEquals("cf_clearance=vega_only", VegaMoviesProvider.resolveCookieForHost("https://vegamovies.latino/post"))
        assertTrue(
            VegaMoviesProvider.resolveCookieForHost("https://hubcloud.foo/drive/123")?.contains("xla=s4t") == true
        )
        assertEquals(null, VegaMoviesProvider.resolveCookieForHost("https://new5.moviesdrive.cyou/search.php"))
        VegaMoviesProvider.clearWafCookiesForTest()
    }

    @Test
    fun findRefreshedMatchPrefersSameServerWithFreshUrl() {
        val expired = StreamItem(
            url = "https://cdn.old/expired.mkv",
            mediaType = StreamMediaType.PROGRESSIVE,
            title = "Movie",
            providerId = "vegamovies",
            providerName = "VegaMovies",
            serverName = "CF Storage",
            qualityBadge = "1080p",
            audioInfo = "Hindi"
        )
        val freshSameUrl = expired.copy()
        val freshOtherServer = expired.copy(url = "https://pixeldrain.new/f1", serverName = "Pixeldrain")
        val freshTarget = expired.copy(url = "https://cdn.new/token2.mkv")

        val picked = MultiProviderResolver.findRefreshedMatch(
            expired,
            listOf(freshSameUrl, freshOtherServer, freshTarget)
        )
        assertNotNull(picked)
        assertEquals("https://cdn.new/token2.mkv", picked!!.url)
        assertEquals("CF Storage", picked.serverName)
    }
}
