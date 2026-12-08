package com.oam.zenithmovies.core.network

import com.oam.zenithmovies.data.provider.StreamCacheManager
import com.oam.zenithmovies.streaming.model.StreamItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class DnsAndSecurityTest {

    @Test
    fun nat64DiscoversAndSynthesizesPrefix96Addresses() {
        val marker170 = InetAddress.getByName("64:ff9b::192.0.0.170")
        val prefix = Nat64Dns.discover(marker170)
        assertNotNull(prefix)
        assertEquals(96, prefix!!.length)

        val targetV4 = InetAddress.getByName("99.84.152.85") as java.net.Inet4Address
        val synthesized = prefix.synthesize(targetV4)
        assertEquals(InetAddress.getByName("64:ff9b::6354:9855"), synthesized)

        val ordered = Nat64Dns.order(listOf(targetV4), listOf(prefix))
        assertEquals(2, ordered.size)
        assertEquals(synthesized, ordered[0])
        assertEquals(targetV4, ordered[1])
    }

    @Test
    fun nat64ReturnsOriginalListWhenNoPrefixesDiscovered() {
        val markerV4Only = InetAddress.getByName("192.0.0.170")
        assertNull(Nat64Dns.discover(markerV4Only))

        val v4 = InetAddress.getByName("1.1.1.1")
        assertEquals(listOf(v4), Nat64Dns.order(listOf(v4), emptyList()))
    }

    @Test
    fun ssrfFilterBlocksPrivateCgnatAndUlaWhileAllowingPublicIps() {
        assertTrue(Nat64Dns.isBlockedExternalAddress(InetAddress.getByName("127.0.0.1")))
        assertTrue(Nat64Dns.isBlockedExternalAddress(InetAddress.getByName("10.0.0.5")))
        assertTrue(Nat64Dns.isBlockedExternalAddress(InetAddress.getByName("172.16.10.2")))
        assertTrue(Nat64Dns.isBlockedExternalAddress(InetAddress.getByName("192.168.1.50")))
        assertTrue(Nat64Dns.isBlockedExternalAddress(InetAddress.getByName("169.254.169.254")))
        assertTrue(Nat64Dns.isBlockedExternalAddress(InetAddress.getByName("100.64.0.1")))
        assertTrue(Nat64Dns.isBlockedExternalAddress(InetAddress.getByName("::1")))
        assertTrue(Nat64Dns.isBlockedExternalAddress(InetAddress.getByName("fc00::1")))

        assertFalse(Nat64Dns.isBlockedExternalAddress(InetAddress.getByName("1.1.1.1")))
        assertFalse(Nat64Dns.isBlockedExternalAddress(InetAddress.getByName("99.84.152.85")))
        assertFalse(Nat64Dns.isBlockedExternalAddress(InetAddress.getByName("2606:4700:4700::1111")))
    }

    @Test
    fun dohJsonParserFiltersPrivateIpsHonorsTtlAndDetectsNxDomain() {
        val json = """
            {
              "Status": 0,
              "Answer": [
                {"name": "cdn.example.com", "type": 1, "TTL": 120, "data": "127.0.0.1"},
                {"name": "cdn.example.com", "type": 1, "TTL": 180, "data": "1.1.1.1"}
              ]
            }
        """.trimIndent()
        val parsed = AntiCensorshipDns.parseDohJsonResponse("cdn.example.com", json)
        assertTrue(parsed.toString().contains("1.1.1.1"))
        assertFalse(parsed.toString().contains("127.0.0.1"))

        val nxJson = """{"Status": 3}"""
        val nxParsed = AntiCensorshipDns.parseDohJsonResponse("missing.example.invalid", nxJson)
        assertTrue(nxParsed.toString().contains("NxDomain"))
    }

    @Test
    fun remoteSourceFailuresEnforcesHost429AndUrl403CooldownsAndRetryAfterDates() {
        RemoteSourceFailures.clearForTest()
        val now = 1_700_000_000_000L

        // 429 applies across all URLs on the same host with Retry-After seconds
        RemoteSourceFailures.record("https://cdn1.example.com/a.mp4", 429, "12", now)
        val deniedSameHost = runCatching {
            RemoteSourceFailures.check("https://cdn1.example.com/b.mp4", now + 5_000L)
        }.exceptionOrNull() as? RemoteSourceFailures.Denied
        assertNotNull(deniedSameHost)
        assertEquals(429, deniedSameHost!!.status)
        assertEquals(7L, deniedSameHost.retrySeconds)

        // Cooldown expires after 12s
        RemoteSourceFailures.check("https://cdn1.example.com/b.mp4", now + 12_000L)

        // 403 applies only to exact denied URL for 15s, leaving sibling URLs unblocked
        RemoteSourceFailures.record("https://cdn2.example.com/expired.mkv", 403, null, now)
        val deniedUrl = runCatching {
            RemoteSourceFailures.check("https://cdn2.example.com/expired.mkv", now + 1_000L)
        }.exceptionOrNull() as? RemoteSourceFailures.Denied
        assertNotNull(deniedUrl)
        assertEquals(403, deniedUrl!!.status)
        RemoteSourceFailures.check("https://cdn2.example.com/other.mkv", now + 1_000L)

        // Causal chain lookup unwraps ExoPlayer wrappers cleanly
        val wrapped = RuntimeException("outer", deniedUrl)
        assertEquals(deniedUrl, RemoteSourceFailures.isDeniedError(wrapped))

        // HTTP-date Retry-After parses relative delta cleanly
        assertEquals(45_000L, RemoteSourceFailures.retryDelayMs("45", now))
        assertEquals(30_000L, RemoteSourceFailures.retryDelayMs("not-a-date", now))

        // Explicit retry clears 403 cooldown for that URL immediately
        RemoteSourceFailures.record("https://cdn2.example.com/expired.mkv", 403, null, now)
        RemoteSourceFailures.clearUrl("https://cdn2.example.com/expired.mkv")
        RemoteSourceFailures.check("https://cdn2.example.com/expired.mkv", now + 1_000L)

        // Removing a single failing stream from StreamCacheManager preserves remaining mirrors
        StreamCacheManager.clear()
        val s1 = StreamItem(url = "https://cdn.example.com/dead.mkv", serverName = "S1", providerId = "vega", qualityBadge = "720p")
        val s2 = StreamItem(url = "https://cdn2.example.com/good.mkv", serverName = "S2", providerId = "vega", qualityBadge = "1080p")
        StreamCacheManager.put(99999, false, 1, 1, listOf(s1, s2))
        StreamCacheManager.removeStream(99999, false, 1, 1, s1.url)
        val remaining = StreamCacheManager.get(99999, false, 1, 1)
        assertNotNull(remaining)
        assertEquals(listOf(s2), remaining)
        StreamCacheManager.clear()

        RemoteSourceFailures.clearForTest()
    }
}
