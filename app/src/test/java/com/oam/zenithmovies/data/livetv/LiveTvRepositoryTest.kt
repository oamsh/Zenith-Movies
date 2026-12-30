package com.oam.zenithmovies.data.livetv

import com.google.gson.JsonParser
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.charset.StandardCharsets

class LiveTvRepositoryTest {

    @Before
    fun setUp() {
        LiveTvRepository.resetForTest()
    }

    @After
    fun tearDown() {
        LiveTvRepository.resetForTest()
    }

    @Test
    fun parseM3uPlaylist_parsesJioDrmTokensHeadersAndKidsCategories() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 tvg-id="144" tvg-logo="https://cdn.example/nick.png" group-title="Kids",Nickelodeon
            #KODIPROP:inputstream.adaptive.license_key=00112233445566778899aabbccddeeff:ffeeddccbbaa99887766554433221100
            #EXTVLCOPT:http-user-agent=CustomTVAgent/2.0
            https://jiotvmb.example/bpk-tv/Nick_MOB/index.mpd?__hdnea__=st=1~exp=2~acl=*|Referer=https://jio.example/

            #EXTINF:-1 tvg-id="sony_ten_1" group-title="Sports",Sony Ten 1 HD
            https://slivcdn.example/ten1/master.m3u8
        """.trimIndent()

        val jioChannels = LiveTvRepository.parseM3uPlaylist(m3u, LiveTvRepository.M3uParseMode.JIO)
        assertEquals(2, jioChannels.size)

        val nick = jioChannels[0]
        assertEquals("144", nick.id)
        assertEquals("Nickelodeon", nick.name)
        assertEquals("Kids", nick.category)
        assertTrue(nick.isJioTv)
        assertEquals(
            "00112233445566778899aabbccddeeff:ffeeddccbbaa99887766554433221100",
            nick.directKeyId
        )
        assertEquals("st=1~exp=2~acl=*", nick.directCookie)
        assertEquals("https://jiotvmb.example/bpk-tv/Nick_MOB/index.mpd?__hdnea__=st=1~exp=2~acl=*", nick.streamUrl)
        assertEquals("CustomTVAgent/2.0", nick.headers?.get("User-Agent"))
        assertEquals("https://jio.example/", nick.headers?.get("Referer"))
    }

    @Test
    fun clearKeyHelper_formatsHexAndBase64UrlKeysCleanly() {
        val jsonBytes = LiveTvClearKeyHelper.createClearKeyJson(
            mapOf("00112233445566778899aabbccddeeff" to "ffeeddccbbaa99887766554433221100")
        )
        val parsed = JsonParser.parseString(String(jsonBytes, StandardCharsets.UTF_8)).asJsonObject
        assertEquals("temporary", parsed.get("type").asString)
        val keys = parsed.getAsJsonArray("keys")
        assertEquals(1, keys.size())
        val first = keys[0].asJsonObject
        assertEquals("oct", first.get("kty").asString)
        assertFalse(first.get("k").asString.contains("="))
        assertFalse(first.get("kid").asString.contains("="))
    }

    @Test
    fun relayUrlNormalization_rewritesJpPrimehomeCid() {
        val normalized = LiveTvRepository.normalizeRelayUrl("https://cdns.jp-primehome.com:8000/play?cid=abc123")
        assertTrue(normalized.startsWith("http://103.255.250.188:5002/abc123.m3u8"))
        assertEquals("http://cdns.jp-primehome.com:8000/live/stream.m3u8", LiveTvRepository.normalizeRelayUrl("https://cdns.jp-primehome.com:8000/live/stream.m3u8"))
    }

    @Test
    fun isNewsChannel_identifiesIndianAndInternationalNewsWithoutFalsePositives() {
        assertTrue(LiveTvRepository.isNewsChannel("Aaj Tak HD", "Waves"))
        assertTrue(LiveTvRepository.isNewsChannel("NDTV 24x7", "LG TV"))
        assertTrue(LiveTvRepository.isNewsChannel("Republic Bharat", "LG TV"))
        assertTrue(LiveTvRepository.isNewsChannel("Al Jazeera English", "General"))
        assertTrue(LiveTvRepository.isNewsChannel("Times Now", "DishTV"))
        assertTrue(LiveTvRepository.isNewsChannel("Wion", "DishTV"))
        assertTrue(LiveTvRepository.isNewsChannel("CNBC TV18", "Business"))
        assertFalse(LiveTvRepository.isNewsChannel("Sony BBC Earth HD", "Infotainment"))
        assertFalse(LiveTvRepository.isNewsChannel("Sony SAB HD", "Entertainment"))
    }
}
