package com.oam.zenithmovies.core.network

import com.oam.zenithmovies.data.provider.MultiProviderResolver
import com.oam.zenithmovies.data.provider.StreamCacheManager
import com.oam.zenithmovies.data.repository.ServerPreference
import com.oam.zenithmovies.streaming.diagnostics.MediaTelemetryContext
import com.oam.zenithmovies.streaming.engine.StreamFastArbiter
import com.oam.zenithmovies.streaming.model.StreamItem
import com.oam.zenithmovies.streaming.model.StreamMediaType
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.net.InetAddress
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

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

    @Test
    fun remoteSourceFailuresTracksUnreachableHostsAndClearsOnNetworkChange() {
        RemoteSourceFailures.clearForTest()
        val now = 1_700_000_000_000L

        assertEquals(6L, NetworkClient.MEDIA_CONNECT_TIMEOUT_SECONDS)

        assertTrue(
            RemoteSourceFailures.isConnectFailure(
                SocketTimeoutException("failed to connect to store-eu-par-2.gofile.io/45.112.123.224 after 6000ms")
            )
        )
        assertTrue(RemoteSourceFailures.isConnectFailure(ConnectException("Connection refused")))
        assertTrue(RemoteSourceFailures.isConnectFailure(UnknownHostException("Unable to resolve host")))
        assertFalse(RemoteSourceFailures.isConnectFailure(SocketException("Socket closed")))

        val gofileUrlA = "https://store-eu-par-2.gofile.io/download/web/movie1.mkv"
        val gofileUrlB = "https://store-eu-par-2.gofile.io/download/web/movie2.mkv"
        RemoteSourceFailures.recordHostUnreachable(gofileUrlA, now)
        RemoteSourceFailures.record("https://cdn1.example.com/a.mp4", 429, "20", now)

        assertTrue(RemoteSourceFailures.isHostUnreachable(gofileUrlB, now + 1_000L))
        val denied = runCatching {
            RemoteSourceFailures.check(gofileUrlB, now + 1_000L)
        }.exceptionOrNull() as? RemoteSourceFailures.Denied
        assertNotNull(denied)
        assertEquals(RemoteSourceFailures.STATUS_UNREACHABLE, denied!!.status)

        // Simulating VPN/network change clears unreachable hosts while keeping active 429 cooldowns
        RemoteSourceFailures.clearUnreachableHosts()
        assertFalse(RemoteSourceFailures.isHostUnreachable(gofileUrlB, now + 2_000L))
        RemoteSourceFailures.check(gofileUrlB, now + 2_000L)
        assertNotNull(
            runCatching {
                RemoteSourceFailures.check("https://cdn1.example.com/b.mp4", now + 2_000L)
            }.exceptionOrNull() as? RemoteSourceFailures.Denied
        )

        RemoteSourceFailures.clearForTest()
    }

    @Test
    fun multiProviderAndArbiterSkipUnreachableGofileAndPreferPixeldrain() = runBlocking {
        RemoteSourceFailures.clearForTest()
        StreamFastArbiter.clearCache()

        val gofile = StreamItem(
            url = "https://store-eu-par-2.gofile.io/download/web/street.mkv",
            serverName = "Gofile",
            providerId = "vegamovies",
            qualityBadge = "1080p",
            mediaType = StreamMediaType.PROGRESSIVE
        )
        val pixeldrain = StreamItem(
            url = "https://pixeldrain.dev/api/file/abc123",
            serverName = "Pixeldrain",
            providerId = "vegamovies",
            qualityBadge = "1080p",
            mediaType = StreamMediaType.PROGRESSIVE
        )

        val defaultSorted = MultiProviderResolver.sortStreams(listOf(gofile, pixeldrain))
        assertEquals("Pixeldrain", defaultSorted.first().serverName)

        // Even with a saved Gofile preference, once Gofile fails connect it gets demoted
        val gofilePref = ServerPreference(
            mediaKey = "movie_123",
            serverName = "Gofile",
            providerId = "vegamovies",
            qualityBadge = "1080p"
        )
        val withPrefBeforeFailure = MultiProviderResolver.sortStreams(listOf(pixeldrain, gofile), gofilePref)
        assertEquals("Gofile", withPrefBeforeFailure.first().serverName)

        val fakeClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                if (req.url.host.contains("gofile.io")) {
                    throw SocketTimeoutException("failed to connect to ${req.url.host}/45.112.123.224 (port 443) after 3000ms")
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(206)
                    .message("Partial Content")
                    .addHeader("Content-Type", "video/x-matroska")
                    .addHeader("Content-Range", "bytes 0-65535/1000000")
                    .body(ByteArray(1024).toResponseBody("video/x-matroska".toMediaType()))
                    .build()
            }
            .build()

        val selected = StreamFastArbiter.findFastestHealthyStream(
            candidates = listOf(gofile, pixeldrain),
            client = fakeClient
        )
        assertNotNull(selected)
        assertEquals("Pixeldrain", selected!!.serverName)
        assertTrue(RemoteSourceFailures.isHostUnreachable(gofile.url))

        val sortedAfterFailure = MultiProviderResolver.sortStreams(listOf(gofile, pixeldrain), gofilePref)
        assertEquals("Pixeldrain", sortedAfterFailure.first().serverName)

        // Pinned telemetry context retains original sessionId even after active session switches
        var currentActiveSession = "session-gofile"
        val pinned = currentActiveSession
        val telemetryCtx = MediaTelemetryContext(
            sessionIdProvider = { pinned },
            providerLabel = "vegamovies/Gofile"
        )
        currentActiveSession = "session-pixeldrain"
        assertEquals("session-gofile", telemetryCtx.sessionIdProvider())

        RemoteSourceFailures.clearUnreachableHosts()
        StreamFastArbiter.clearCache()
        RemoteSourceFailures.clearForTest()
    }

    @Test
    fun dnsSpeedBenchmarkMeasuresAllProvidersAndStreamsLiveCallbacks() = runBlocking {
        try {
            AntiCensorshipDns.speedProbeOverrideForTest = { provider, _ ->
                when (provider) {
                    AntiCensorshipDns.DnsProvider.CLOUDFLARE -> AntiCensorshipDns.DnsSpeedResult(provider, 35L, true)
                    AntiCensorshipDns.DnsProvider.GOOGLE -> AntiCensorshipDns.DnsSpeedResult(provider, 82L, true)
                    AntiCensorshipDns.DnsProvider.ADGUARD -> AntiCensorshipDns.DnsSpeedResult(provider, 120L, true)
                    AntiCensorshipDns.DnsProvider.SYSTEM -> AntiCensorshipDns.DnsSpeedResult(provider, null, false)
                }
            }
            val streamed = mutableListOf<AntiCensorshipDns.DnsSpeedResult>()
            val map = AntiCensorshipDns.measureAllProvidersSpeed(
                testHost = "api.themoviedb.org",
                onProviderMeasured = { streamed.add(it) }
            )
            assertEquals(4, map.size)
            assertEquals(4, streamed.size)
            assertEquals(35L, map[AntiCensorshipDns.DnsProvider.CLOUDFLARE]?.latencyMs)
            assertFalse(map[AntiCensorshipDns.DnsProvider.SYSTEM]?.isReachable ?: true)
        } finally {
            AntiCensorshipDns.clearCacheForTest()
        }
    }

    @Test
    fun dnsReachabilityRankingPrefersNativeIpOverNat64WhenBothReachable() {
        val nativeV4 = InetAddress.getByName("104.21.48.147")
        val nat64V6 = InetAddress.getByName("64:ff9b::6815:3093")
        val nativeSet = setOf(nativeV4)

        val dualStack = AntiCensorshipDns.rankReachableAddresses(
            addresses = listOf(nat64V6, nativeV4),
            nativeAddresses = nativeSet
        ) { addr ->
            if (addr == nat64V6) 1_000_000L else 40_000_000L
        }
        assertEquals(listOf(nativeV4, nat64V6), dualStack)

        val ipv6OnlyNetwork = AntiCensorshipDns.rankReachableAddresses(
            addresses = listOf(nat64V6, nativeV4),
            nativeAddresses = nativeSet
        ) { addr ->
            if (addr == nat64V6) 5_000_000L else null
        }
        assertEquals(listOf(nat64V6, nativeV4), ipv6OnlyNetwork)
    }

    @Test
    fun dualStackIpv6PreferencePrioritizesReachableNativeIpv6WithIpv4Fallback() {
        val nativeV6 = InetAddress.getByName("2606:4700:3032::ac43:d992")
        val nativeV4 = InetAddress.getByName("104.21.75.81")
        val nativeSet = setOf(nativeV6, nativeV4)

        val dualStack = AntiCensorshipDns.rankReachableAddresses(
            addresses = listOf(nativeV4, nativeV6),
            nativeAddresses = nativeSet,
            preferNativeIpv6 = true
        ) { addr ->
            // Even when IPv4 TCP SYN/ACK is slightly faster, dual-stack native IPv6 is prioritized
            // to avoid congested IPv4 peering while retaining IPv4 as immediate fallback.
            if (addr == nativeV4) 20_000_000L else 45_000_000L
        }
        assertEquals(listOf(nativeV6, nativeV4), dualStack)

        // When IPv6 is unreachable (IPv4-only carrier), native IPv4 wins with zero stall.
        val ipv4OnlyCarrier = AntiCensorshipDns.rankReachableAddresses(
            addresses = listOf(nativeV6, nativeV4),
            nativeAddresses = nativeSet,
            preferNativeIpv6 = true
        ) { addr ->
            if (addr == nativeV4) 25_000_000L else null
        }
        assertEquals(listOf(nativeV4, nativeV6), ipv4OnlyCarrier)
    }
}
