package com.oam.zenithmovies.data.provider

import androidx.media3.common.MimeTypes
import com.oam.zenithmovies.streaming.model.StreamMediaType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NewFastProvidersTest {

    @After
    fun tearDown() {
        MultiProviderResolver.clearAllEmbedProbeStateForTest()
    }

    @Test
    fun freekzGeneratesTokenAndSelectsOriginalPlusHindiDub() {
        val tok = FreekzProvider.generateClientToken(1700000000L)
        assertTrue(tok.startsWith("1700000000,"))
        assertEquals(32, tok.substringAfter(',').length)

        val candidates = listOf(
            FreekzProvider.SubjectCandidate("101", "Avengers: Endgame", "avengers-endgame", 1, "2019-04-26", "", true),
            FreekzProvider.SubjectCandidate("102", "Avengers: Endgame [Hindi]", "avengers-endgame-hin", 1, "2019-04-26", "Hindi Dub", true),
            FreekzProvider.SubjectCandidate("103", "Avengers: Infinity War", "infinity-war", 1, "2018-04-27", "", true)
        )
        val picked = FreekzProvider.selectBestCandidates(candidates, "Avengers: Endgame", "2019", isTv = false, season = 1)
        assertEquals(listOf("101", "102"), picked.map { it.subjectId })
    }

    @Test
    fun bingrParsesEdgeHlsAndSubtitles() {
        val json = """
            {
              "provider": {"id": "orbit", "label": "Edge"},
              "streams": [
                {
                  "url": "https://api.rousav.tech/p/abc/master.m3u8",
                  "type": "hls",
                  "quality": "4K 2160p",
                  "language": "hi",
                  "subtitles": [{"url": "https://subs.example/hi.vtt", "label": "Hindi"}]
                }
              ]
            }
        """.trimIndent()
        val streams = BingrProvider.parseDecodedPayload(json, "https://bingr.st", "Jawan")
        assertEquals(1, streams.size)
        assertEquals("bingr", streams[0].providerId)
        assertEquals("4K", streams[0].qualityBadge)
        assertEquals(StreamMediaType.HLS, streams[0].mediaType)
        assertEquals("https://bingr.st/", streams[0].headers["Referer"])
        assertEquals(1, streams[0].subtitles.size)
    }

    @Test
    fun sevenMoviesParsesCinezoMultiAudioHlsAndDirect() {
        val json = """
            {
              "quality": {"resolution": "2160p"},
              "audio": [{"language": "hi"}, {"language": "en"}],
              "stream": {
                "hls": "https://media.punkflix.net/s/abc/index.m3u8",
                "direct": "https://cdn.punkflix.net/movie.mkv"
              },
              "subtitles": [{"url": "https://subs.punkflix.net/en.vtt", "language": "en", "title": "English"}]
            }
        """.trimIndent()
        val streams = SevenMoviesProvider.parseCinezoPayload(json, "Avengers: Endgame")
        assertEquals(2, streams.size)
        assertEquals(StreamMediaType.HLS, streams[0].mediaType)
        assertEquals(StreamMediaType.PROGRESSIVE, streams[1].mediaType)
        assertEquals(MimeTypes.VIDEO_MATROSKA, streams[1].mimeType)
        assertTrue(streams[0].isMultiAudio)
        assertEquals("4K", streams[0].qualityBadge)
    }

    @Test
    fun arrowTvParsesVidCineDashAndQualities() {
        val dashJson = """
            {
              "source": {
                "url": "https://proxy.yenime.net/manifest.mpd?id=1",
                "type": "dash",
                "label": "Zendaya",
                "defaultQuality": "720p"
              }
            }
        """.trimIndent()
        val dash = ArrowTvProvider.parseSourceJson(dashJson, "Zendaya", "Avengers: Endgame")
        assertEquals(1, dash.size)
        assertEquals(StreamMediaType.DASH, dash[0].mediaType)
        assertEquals(MimeTypes.APPLICATION_MPD, dash[0].mimeType)
        assertEquals("720p", dash[0].qualityBadge)
    }

    @Test
    fun dahmerMoviesParsesMovieAndSeriesStremioPayloads() {
        val stremioJson = """
            {
              "streams": [
                {"url": "https://cdn.111477.xyz/strem/Stranger.Things.S01E01.2160p.REMUX.mkv", "title": "1080p BluRay • 3.9 GB"},
                {"url": "https://cdn.111477.xyz/bad/archive.zip", "title": "Archive"}
              ]
            }
        """.trimIndent()
        val streams = DahmerTvProvider.parseStremioResponse(stremioJson, "Stranger Things")
        assertEquals(1, streams.size)
        assertEquals("dahmer_tv", streams[0].providerId)
        assertEquals("4K", streams[0].qualityBadge)
    }

    @Test
    fun castleDerivesKeyAndMatchesMovieOrSeries() {
        val key = CastleProvider.deriveAesKey("MTIzNDU2Nzg5MA==")
        assertEquals(16, key.size)
        assertEquals("1234567890T!BgJB", String(key, Charsets.UTF_8))

        val env = com.google.gson.JsonParser.parseString(
            """
            {
              "data": {
                "rows": [
                  {"id": "111", "title": "Stranger Things", "movieType": "1"},
                  {"id": "222", "title": "Avengers: Endgame", "movieType": "2"}
                ]
              }
            }
            """.trimIndent()
        ).asJsonObject
        assertEquals("222", CastleProvider.pickBestSearchMatchId(env, "Avengers: Endgame", "2019", isTv = false))
        assertEquals("111", CastleProvider.pickBestSearchMatchId(env, "Stranger Things", "2016", isTv = true))
    }
}
