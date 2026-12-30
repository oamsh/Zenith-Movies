package com.oam.zenithmovies.core.network

import android.util.Log
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.UnknownHostException
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Resilient DNS Resolver designed to bypass Indian ISP DNS censorship and blocks (Reliance Jio, etc.).
 *
 * Features:
 * - RFC 8484/JSON DNS-over-HTTPS via Cloudflare (1.1.1.1 / 1.0.0.1), Google (8.8.8.8), and AdGuard.
 * - Bounded TTL-aware in-memory cache honoring DNS record TTLs (60s–1h).
 * - SSRF / hijack protection filtering private, loopback, CGNAT, and ULA addresses.
 * - NXDOMAIN distinction and single transient retry with stale connection eviction.
 * - RFC 7050 NAT64 prefix discovery and IPv6 synthesis for IPv6-only mobile carriers.
 */
object AntiCensorshipDns : Dns {

    private const val TAG = "AntiCensorshipDns"
    private const val MIN_TTL_MS = 60_000L
    private const val MAX_TTL_MS = 3_600_000L
    private const val DEFAULT_FALLBACK_TTL_MS = 300_000L
    private const val STALE_GRACE_MS = 10 * 60_000L
    private const val MAX_CACHE_ENTRIES = 512

    private data class CacheEntry(
        val addresses: List<InetAddress>,
        val expiresAtMs: Long
    )

    private val dnsCache = ConcurrentHashMap<String, CacheEntry>()
    private val dualStackCache = ConcurrentHashMap<String, CacheEntry>()
    private val hostLookupLocks = ConcurrentHashMap<String, Any>()
    private val refreshingHosts = ConcurrentHashMap.newKeySet<String>()

    private data class DohEndpoint(
        val label: String,
        val urlTemplate: String,
        val acceptHeader: String
    )

    internal sealed class DohQueryResult {
        data class Resolved(val addresses: List<InetAddress>, val ttlMs: Long) : DohQueryResult()
        data object NxDomain : DohQueryResult()
        data object Failed : DohQueryResult()
    }

    private val dnsCacheCleanup = Unit // cache storage declared above

    // Known fallback Anycast IPs for TMDB API and CDN (bypasses total ISP DNS blockage)
    private val HARDCODED_FALLBACKS = mapOf(
        "api.themoviedb.org" to listOf(
            "99.84.152.85",
            "99.84.152.8",
            "99.84.152.32",
            "99.84.152.53",
            "13.224.245.63",
            "13.224.245.92",
            "49.44.79.236"
        ),
        "image.tmdb.org" to listOf(
            "84.17.38.227",
            "79.127.213.216",
            "143.244.50.84",
            "143.244.50.85"
        ),
        "tmdb-image-prod.b-cdn.net" to listOf(
            "84.17.38.227",
            "79.127.213.216"
        )
    )

    private val CLOUDFLARE_PRIMARY = DohEndpoint(
        label = "Cloudflare DoH",
        urlTemplate = "https://1.1.1.1/dns-query?name=%s&type=A",
        acceptHeader = "application/dns-json"
    )
    private val CLOUDFLARE_PRIMARY_AAAA = DohEndpoint(
        label = "Cloudflare DoH (AAAA)",
        urlTemplate = "https://1.1.1.1/dns-query?name=%s&type=AAAA",
        acceptHeader = "application/dns-json"
    )
    private val CLOUDFLARE_SECONDARY = DohEndpoint(
        label = "Cloudflare Secondary DoH (1.0.0.1)",
        urlTemplate = "https://1.0.0.1/dns-query?name=%s&type=A",
        acceptHeader = "application/dns-json"
    )
    private val CLOUDFLARE_SECONDARY_AAAA = DohEndpoint(
        label = "Cloudflare Secondary DoH (1.0.0.1 AAAA)",
        urlTemplate = "https://1.0.0.1/dns-query?name=%s&type=AAAA",
        acceptHeader = "application/dns-json"
    )
    private val GOOGLE_ENDPOINT = DohEndpoint(
        label = "Google DoH (8.8.8.8)",
        urlTemplate = "https://8.8.8.8/resolve?name=%s&type=A",
        acceptHeader = "application/json"
    )
    private val GOOGLE_ENDPOINT_AAAA = DohEndpoint(
        label = "Google DoH (8.8.8.8 AAAA)",
        urlTemplate = "https://8.8.8.8/resolve?name=%s&type=AAAA",
        acceptHeader = "application/json"
    )
    private val ADGUARD_ENDPOINT = DohEndpoint(
        label = "AdGuard DoH",
        urlTemplate = "https://94.140.14.14/resolve?name=%s&type=A",
        acceptHeader = "application/dns-json"
    )
    private val ADGUARD_ENDPOINT_AAAA = DohEndpoint(
        label = "AdGuard DoH (AAAA)",
        urlTemplate = "https://94.140.14.14/resolve?name=%s&type=AAAA",
        acceptHeader = "application/dns-json"
    )

    private val dohQueryExecutor by lazy {
        Executors.newCachedThreadPool { r ->
            Thread(r, "zenith-doh-query").apply { isDaemon = true }
        }
    }

    /**
     * Dual-stack DoH DNS resolver querying A + AAAA concurrently and preferring verified reachable
     * native IPv6 edges over congested IPv4 routes (with instant IPv4 fallback when IPv6 is
     * unreachable). Ideal for hosts whose tokens bind to IP family (e.g. VidSrc.mov).
     */
    val dualStackIpv6FirstDns: Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> =
            lookupDualStack(hostname, preferNativeIpv6 = true)
    }

    private val dohPool = ConnectionPool(8, 2, TimeUnit.MINUTES)

    // Minimal bootstrap client connecting directly to numeric IPs for DoH
    private val dohClient: OkHttpClient by lazy {
        val dispatcher = okhttp3.Dispatcher().apply {
            maxRequests = 128
            maxRequestsPerHost = 64
        }
        OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(dohPool)
            .connectTimeout(1_500, TimeUnit.MILLISECONDS)
            .readTimeout(1_800, TimeUnit.MILLISECONDS)
            .build()
    }

    enum class DnsProvider(
        val id: String,
        val displayName: String,
        val description: String
    ) {
        CLOUDFLARE("cloudflare", "Cloudflare (1.1.1.1)", "Fast, privacy-respecting DNS-over-HTTPS"),
        GOOGLE("google", "Google (8.8.8.8)", "Google Public DNS-over-HTTPS"),
        ADGUARD("adguard", "AdGuard DNS", "Ad-blocking & tracker-filtering DNS"),
        SYSTEM("system", "System Default", "Unencrypted standard ISP DNS")
    }

    data class DnsSpeedResult(
        val provider: DnsProvider,
        val latencyMs: Long?,
        val isReachable: Boolean
    )

    @Volatile
    internal var speedProbeOverrideForTest: (suspend (DnsProvider, String) -> DnsSpeedResult)? = null

    /**
     * Benchmarks all configured [DnsProvider] options concurrently against [testHost]
     * without using the in-memory DNS cache, streaming each result to [onProviderMeasured]
     * as it completes so the UI can show live latency updates.
     */
    suspend fun measureAllProvidersSpeed(
        testHost: String = "api.themoviedb.org",
        onProviderMeasured: (DnsSpeedResult) -> Unit = {}
    ): Map<DnsProvider, DnsSpeedResult> = withContext(Dispatchers.IO) {
        // Evict pooled DoH connections so all providers start on equal footing.
        if (speedProbeOverrideForTest == null) {
            runCatching { dohPool.evictAll() }
        }
        val emitLock = Any()
        val results = coroutineScope {
            DnsProvider.entries.map { provider ->
                async {
                    val override = speedProbeOverrideForTest
                    val result = if (override != null) {
                        override(provider, testHost)
                    } else {
                        probeSingleProvider(provider, testHost)
                    }
                    synchronized(emitLock) {
                        onProviderMeasured(result)
                    }
                    provider to result
                }
            }.awaitAll()
        }
        results.toMap()
    }

    private suspend fun probeSingleProvider(provider: DnsProvider, testHost: String): DnsSpeedResult {
        val startNs = System.nanoTime()
        val ok = when (provider) {
            DnsProvider.CLOUDFLARE -> {
                queryDohEndpoint(CLOUDFLARE_PRIMARY, testHost) is DohQueryResult.Resolved ||
                    queryDohEndpoint(CLOUDFLARE_SECONDARY, testHost) is DohQueryResult.Resolved
            }
            DnsProvider.GOOGLE -> queryDohEndpoint(GOOGLE_ENDPOINT, testHost) is DohQueryResult.Resolved
            DnsProvider.ADGUARD -> queryDohEndpoint(ADGUARD_ENDPOINT, testHost) is DohQueryResult.Resolved
            DnsProvider.SYSTEM -> {
                val addrs = withTimeoutOrNull(3_000L) {
                    resolveSystemFiltered(testHost)
                }.orEmpty()
                addrs.isNotEmpty()
            }
        }
        val elapsedMs = TimeUnit.NANOSECONDS.toMillis((System.nanoTime() - startNs).coerceAtLeast(1_000_000L))
        return DnsSpeedResult(
            provider = provider,
            latencyMs = if (ok) elapsedMs else null,
            isReachable = ok
        )
    }

    @Volatile
    var activeProvider: DnsProvider = DnsProvider.CLOUDFLARE
        private set

    fun setDnsProvider(provider: DnsProvider) {
        activeProvider = provider
        clearCache()
        Log.i(TAG, "DNS provider switched to: ${provider.displayName}")
    }

    /**
     * Clears cached DNS entries (e.g., when VPN or active network interface changes).
     */
    fun clearCache() {
        dnsCache.clear()
        dualStackCache.clear()
        refreshingHosts.clear()
    }

    fun invalidateHost(hostname: String) {
        val clean = hostname.lowercase().trim()
        if (clean.isNotBlank()) {
            dnsCache.remove(clean)
            dualStackCache.remove(clean)
            refreshingHosts.remove(clean)
        }
    }

    fun prewarmHosts(vararg hostnames: String) {
        for (raw in hostnames) {
            val host = raw.trim().lowercase()
            if (host.isBlank()) continue
            val existing = dnsCache[host]
            if (existing != null && System.currentTimeMillis() < existing.expiresAtMs) continue
            dohQueryExecutor.execute {
                runCatching { lookup(host) }
            }
        }
    }

    fun initFromPreferences(context: android.content.Context) {
        val prefs = context.getSharedPreferences("zenith_dns_prefs", android.content.Context.MODE_PRIVATE)
        val savedId = prefs.getString("dns_provider_id", DnsProvider.CLOUDFLARE.id) ?: DnsProvider.CLOUDFLARE.id
        val matched = DnsProvider.entries.firstOrNull { it.id == savedId } ?: DnsProvider.CLOUDFLARE
        activeProvider = matched
    }

    fun saveDnsProvider(context: android.content.Context, provider: DnsProvider) {
        setDnsProvider(provider)
        val prefs = context.getSharedPreferences("zenith_dns_prefs", android.content.Context.MODE_PRIVATE)
        prefs.edit().putString("dns_provider_id", provider.id).apply()
    }

    override fun lookup(hostname: String): List<InetAddress> {
        val lowerHost = hostname.lowercase().trim()
        val now = System.currentTimeMillis()
        val startNs = System.nanoTime()

        fun elapsedMs(): Long = TimeUnit.NANOSECONDS.toMillis((System.nanoTime() - startNs).coerceAtLeast(0L))

        // 1. Check TTL-valid or stale-grace cached resolved entry
        dnsCache[lowerHost]?.let { entry ->
            if (now < entry.expiresAtMs && entry.addresses.isNotEmpty()) {
                runCatching {
                    com.oam.zenithmovies.streaming.diagnostics.StreamingDiagnostics.recordDnsResolution(
                        lowerHost,
                        "cache",
                        0L
                    )
                }
                return entry.addresses
            }
            if (now < entry.expiresAtMs + STALE_GRACE_MS && entry.addresses.isNotEmpty()) {
                if (refreshingHosts.add(lowerHost)) {
                    dohQueryExecutor.execute {
                        try {
                            resolveAndCacheLocked(hostname, lowerHost, System.currentTimeMillis())
                        } catch (_: Exception) {
                        } finally {
                            refreshingHosts.remove(lowerHost)
                        }
                    }
                }
                return entry.addresses
            }
        }

        // Localhost / numeric loopback stays system-local without DoH
        if (lowerHost == "localhost" || lowerHost.endsWith(".local")) {
            return Dns.SYSTEM.lookup(hostname)
        }

        val lock = hostLookupLocks.getOrPut(lowerHost) { Any() }
        synchronized(lock) {
            val refreshedNow = System.currentTimeMillis()
            dnsCache[lowerHost]?.let { entry ->
                if (refreshedNow < entry.expiresAtMs + STALE_GRACE_MS && entry.addresses.isNotEmpty()) {
                    return entry.addresses
                }
                dnsCache.remove(lowerHost, entry)
            }

            val resolved = resolveAndCacheLocked(hostname, lowerHost, refreshedNow)
            val routeLabel = if (activeProvider == DnsProvider.SYSTEM) "system" else "doh:${activeProvider.id}"
            runCatching {
                com.oam.zenithmovies.streaming.diagnostics.StreamingDiagnostics.recordDnsResolution(
                    lowerHost,
                    routeLabel,
                    elapsedMs()
                )
            }
            return resolved
        }
    }

    private fun resolveAndCacheLocked(
        hostname: String,
        lowerHost: String,
        now: Long
    ): List<InetAddress> {
        // 2. If user explicitly configured System DNS, use System DNS directly
        if (activeProvider == DnsProvider.SYSTEM) {
            val systemResult = resolveSystemFiltered(hostname)
            if (systemResult.isNotEmpty()) {
                val ordered = finalizeCandidateOrder(systemResult)
                putCache(lowerHost, ordered, DEFAULT_FALLBACK_TTL_MS, now)
                return ordered
            }
        }

        // 3. Prioritize DoH for selected providers & censored domains (single transient retry if needed)
        val isTargetCensoredDomain = lowerHost.contains("themoviedb.org") || lowerHost.contains("tmdb.org")

        val dohOutcome = resolveViaDoH(lowerHost)
        if (dohOutcome is DohQueryResult.Resolved) {
            val ordered = finalizeCandidateOrder(dohOutcome.addresses)
            putCache(lowerHost, ordered, dohOutcome.ttlMs, now)
            return ordered
        }

        // If DoH explicitly reported NXDOMAIN across authoritative resolvers, check system only on private/custom nets
        if (dohOutcome is DohQueryResult.Failed || isTargetCensoredDomain) {
            val systemFallback = resolveSystemFiltered(hostname)
            if (systemFallback.isNotEmpty()) {
                val ordered = finalizeCandidateOrder(systemFallback)
                putCache(lowerHost, ordered, DEFAULT_FALLBACK_TTL_MS, now)
                return ordered
            }
        }

        // 4. Ultimate Fallback: Pre-configured Anycast CDN IPs for critical metadata hosts
        val fallbackIps = HARDCODED_FALLBACKS[lowerHost]
        if (!fallbackIps.isNullOrEmpty()) {
            val addresses = fallbackIps.mapNotNull { ip ->
                runCatching { InetAddress.getByAddress(hostname, InetAddress.getByName(ip).address) }.getOrNull()
            }
            if (addresses.isNotEmpty()) {
                val ordered = orderWithNat64(addresses)
                runCatching { Log.w(TAG, "DNS resolution bypassed using hardcoded Anycast IPs for $hostname") }
                putCache(lowerHost, ordered, DEFAULT_FALLBACK_TTL_MS, now)
                return ordered
            }
        }

        if (dohOutcome is DohQueryResult.NxDomain) {
            throw UnknownHostException("Domain does not exist (NXDOMAIN): $hostname")
        }
        throw UnknownHostException("Unable to resolve host '$hostname' via System DNS or DoH")
    }

    /**
     * Resolves both IPv6 (`AAAA`) and IPv4 (`A`) records via DoH / System DNS and ranks verified
     * reachable endpoints, placing native IPv6 first when [preferNativeIpv6] is true.
     */
    fun lookupDualStack(
        hostname: String,
        preferNativeIpv6: Boolean = true
    ): List<InetAddress> {
        val lowerHost = hostname.lowercase().trim()
        val now = System.currentTimeMillis()
        val startNs = System.nanoTime()

        fun elapsedMs(): Long = TimeUnit.NANOSECONDS.toMillis((System.nanoTime() - startNs).coerceAtLeast(0L))

        dualStackCache[lowerHost]?.let { entry ->
            if (now < entry.expiresAtMs && entry.addresses.isNotEmpty()) {
                runCatching {
                    com.oam.zenithmovies.streaming.diagnostics.StreamingDiagnostics.recordDnsResolution(
                        lowerHost,
                        "cache_dual",
                        0L
                    )
                }
                return entry.addresses
            }
            dualStackCache.remove(lowerHost, entry)
        }

        if (lowerHost == "localhost" || lowerHost.endsWith(".local")) {
            return Dns.SYSTEM.lookup(hostname)
        }

        if (activeProvider == DnsProvider.SYSTEM) {
            val sysResult = resolveSystemFiltered(hostname, preferIpv6 = preferNativeIpv6)
            if (sysResult.isNotEmpty()) {
                val ordered = finalizeCandidateOrderDualStack(sysResult, preferNativeIpv6)
                putDualStackCache(lowerHost, ordered, DEFAULT_FALLBACK_TTL_MS, now)
                runCatching {
                    com.oam.zenithmovies.streaming.diagnostics.StreamingDiagnostics.recordDnsResolution(
                        lowerHost,
                        "system_dual",
                        elapsedMs()
                    )
                }
                return ordered
            }
        }

        val v4Future = dohQueryExecutor.submit(Callable { resolveViaDoH(lowerHost, orderedEndpoints()) })
        val v6Future = dohQueryExecutor.submit(Callable { resolveViaDoH(lowerHost, orderedAaaaEndpoints()) })
        val v4Outcome = runCatching { v4Future.get(4_500L, TimeUnit.MILLISECONDS) }.getOrDefault(DohQueryResult.Failed)
        val v6Outcome = runCatching { v6Future.get(4_500L, TimeUnit.MILLISECONDS) }.getOrDefault(DohQueryResult.Failed)

        val resolvedList = ArrayList<InetAddress>()
        var ttlMs = DEFAULT_FALLBACK_TTL_MS
        if (v6Outcome is DohQueryResult.Resolved) {
            resolvedList.addAll(v6Outcome.addresses)
            ttlMs = minOf(ttlMs, v6Outcome.ttlMs)
        }
        if (v4Outcome is DohQueryResult.Resolved) {
            resolvedList.addAll(v4Outcome.addresses)
            ttlMs = minOf(ttlMs, v4Outcome.ttlMs)
        }
        val distinctNative = resolvedList.distinct()
        if (distinctNative.isNotEmpty()) {
            val ordered = finalizeCandidateOrderDualStack(distinctNative, preferNativeIpv6)
            putDualStackCache(lowerHost, ordered, ttlMs, now)
            runCatching {
                com.oam.zenithmovies.streaming.diagnostics.StreamingDiagnostics.recordDnsResolution(
                    lowerHost,
                    "doh_dual:${activeProvider.id}",
                    elapsedMs()
                )
            }
            return ordered
        }

        val sysFallback = resolveSystemFiltered(hostname, preferIpv6 = preferNativeIpv6)
        if (sysFallback.isNotEmpty()) {
            val ordered = finalizeCandidateOrderDualStack(sysFallback, preferNativeIpv6)
            putDualStackCache(lowerHost, ordered, DEFAULT_FALLBACK_TTL_MS, now)
            runCatching {
                com.oam.zenithmovies.streaming.diagnostics.StreamingDiagnostics.recordDnsResolution(
                    lowerHost,
                    "system_dual_fallback",
                    elapsedMs()
                )
            }
            return ordered
        }

        if (v4Outcome is DohQueryResult.NxDomain && v6Outcome !is DohQueryResult.Resolved) {
            throw UnknownHostException("Domain does not exist (NXDOMAIN): $hostname")
        }
        throw UnknownHostException("Unable to resolve dual-stack host '$hostname' via System DNS or DoH")
    }

    private fun resolveSystemFiltered(hostname: String, preferIpv6: Boolean = false): List<InetAddress> {
        return try {
            Dns.SYSTEM.lookup(hostname)
                .filterNot { Nat64Dns.isBlockedExternalAddress(it) }
                .sortedBy { addr ->
                    if (preferIpv6) {
                        if (addr is java.net.Inet6Address) 0 else 1
                    } else {
                        if (addr is Inet4Address) 0 else 1
                    }
                }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private val reachabilityExecutor by lazy {
        Executors.newCachedThreadPool { r ->
            Thread(r, "zenith-dns-probe").apply { isDaemon = true }
        }
    }

    private fun finalizeCandidateOrder(nativeAddresses: List<InetAddress>): List<InetAddress> {
        val withNat64 = orderWithNat64(nativeAddresses)
        if (withNat64.size <= 1) return withNat64
        val nativeSet = nativeAddresses.toSet()
        return rankReachableAddresses(
            addresses = withNat64,
            nativeAddresses = nativeSet
        ) { addr -> probeTcpReachabilityNs(addr, port = 443, timeoutMs = 450) }
    }

    private fun finalizeCandidateOrderDualStack(
        nativeAddresses: List<InetAddress>,
        preferNativeIpv6: Boolean
    ): List<InetAddress> {
        val v6 = nativeAddresses.filterIsInstance<java.net.Inet6Address>().take(4)
        val v4 = nativeAddresses.filterIsInstance<Inet4Address>().take(4)
        val balancedNative = if (preferNativeIpv6) (v6 + v4) else (v4 + v6)
        val withNat64 = if (v6.isNotEmpty()) {
            balancedNative
        } else {
            orderWithNat64(balancedNative)
        }
        val nativeSet = nativeAddresses.toSet()
        return rankReachableAddresses(
            addresses = withNat64,
            nativeAddresses = nativeSet,
            preferNativeIpv6 = preferNativeIpv6,
            maxWaitMs = 1_600L
        ) { addr -> probeTcpReachabilityNs(addr, port = 443, timeoutMs = 1_400) }
    }

    private fun probeTcpReachabilityNs(addr: InetAddress, port: Int, timeoutMs: Int): Long? {
        if (addr.isLoopbackAddress || addr.isAnyLocalAddress) return null
        val start = System.nanoTime()
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(addr, port), timeoutMs)
            }
            (System.nanoTime() - start).coerceAtLeast(1L)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Ranks multi-IP DNS results by parallel TCP reachability so blackholed edge nodes
     * (common on CDN Anycast/GeoDNS pools) are demoted behind live responsive edges.
     * When [nativeAddresses] is non-empty, reachable native IPv4/IPv6 edges take precedence
     * over synthesized NAT64 addresses so dual-stack/Wi-Fi traffic avoids slow NAT64 translation,
     * while IPv6-only cellular networks still route cleanly via NAT64 when direct IPv4 is unreachable.
     */
    internal fun rankReachableAddresses(
        addresses: List<InetAddress>,
        nativeAddresses: Set<InetAddress> = emptySet(),
        preferNativeIpv6: Boolean = false,
        maxWaitMs: Long = 1_050L,
        probe: (InetAddress) -> Long?
    ): List<InetAddress> {
        if (addresses.size <= 1) return addresses
        val candidates = addresses.take(8)
        val futures = candidates.map { addr ->
            addr to reachabilityExecutor.submit(Callable { probe(addr) })
        }
        val deadlineNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(maxWaitMs)
        val rtts = HashMap<InetAddress, Long>(candidates.size)
        for ((addr, fut) in futures) {
            val remainingNs = (deadlineNs - System.nanoTime()).coerceAtLeast(1L)
            val rtt = runCatching { fut.get(remainingNs, TimeUnit.NANOSECONDS) }.getOrNull()
            if (rtt != null) {
                rtts[addr] = rtt
            } else {
                fut.cancel(true)
            }
        }
        if (rtts.isEmpty()) return addresses
        val reachable = addresses.filter { it in rtts }.sortedWith(
            compareBy<InetAddress> { addr ->
                if (nativeAddresses.isNotEmpty() && addr !in nativeAddresses) 1 else 0
            }.thenBy { addr ->
                if (preferNativeIpv6 && addr in nativeAddresses) {
                    if (addr is java.net.Inet6Address) 0 else 1
                } else {
                    0
                }
            }.thenBy { rtts[it] ?: Long.MAX_VALUE }
        )
        val remaining = addresses.filterNot { it in rtts }
        return reachable + remaining
    }

    private fun orderWithNat64(addresses: List<InetAddress>): List<InetAddress> {
        val v4First = addresses.sortedBy { if (it is Inet4Address) 0 else 1 }
        return try {
            Nat64Dns.networkAddresses(v4First)
        } catch (_: Exception) {
            v4First
        }
    }

    private fun putCache(hostname: String, addresses: List<InetAddress>, ttlMs: Long, now: Long) {
        if (dnsCache.size >= MAX_CACHE_ENTRIES) {
            val expiredKeys = dnsCache.entries.filter { now >= it.value.expiresAtMs }.map { it.key }
            expiredKeys.forEach { dnsCache.remove(it) }
            if (dnsCache.size >= MAX_CACHE_ENTRIES) {
                dnsCache.clear()
            }
        }
        dnsCache[hostname] = CacheEntry(
            addresses = addresses,
            expiresAtMs = now + ttlMs.coerceIn(MIN_TTL_MS, MAX_TTL_MS)
        )
    }

    private fun putDualStackCache(hostname: String, addresses: List<InetAddress>, ttlMs: Long, now: Long) {
        if (dualStackCache.size >= MAX_CACHE_ENTRIES) {
            val expiredKeys = dualStackCache.entries.filter { now >= it.value.expiresAtMs }.map { it.key }
            expiredKeys.forEach { dualStackCache.remove(it) }
            if (dualStackCache.size >= MAX_CACHE_ENTRIES) {
                dualStackCache.clear()
            }
        }
        dualStackCache[hostname] = CacheEntry(
            addresses = addresses,
            expiresAtMs = now + ttlMs.coerceIn(MIN_TTL_MS, MAX_TTL_MS)
        )
    }

    private fun orderedEndpoints(): List<DohEndpoint> = when (activeProvider) {
        DnsProvider.ADGUARD -> listOf(ADGUARD_ENDPOINT, CLOUDFLARE_PRIMARY, GOOGLE_ENDPOINT, CLOUDFLARE_SECONDARY)
        DnsProvider.GOOGLE -> listOf(GOOGLE_ENDPOINT, CLOUDFLARE_PRIMARY, CLOUDFLARE_SECONDARY)
        else -> listOf(CLOUDFLARE_PRIMARY, GOOGLE_ENDPOINT, CLOUDFLARE_SECONDARY)
    }

    private fun orderedAaaaEndpoints(): List<DohEndpoint> = when (activeProvider) {
        DnsProvider.ADGUARD -> listOf(ADGUARD_ENDPOINT_AAAA, CLOUDFLARE_PRIMARY_AAAA, GOOGLE_ENDPOINT_AAAA, CLOUDFLARE_SECONDARY_AAAA)
        DnsProvider.GOOGLE -> listOf(GOOGLE_ENDPOINT_AAAA, CLOUDFLARE_PRIMARY_AAAA, CLOUDFLARE_SECONDARY_AAAA)
        else -> listOf(CLOUDFLARE_PRIMARY_AAAA, GOOGLE_ENDPOINT_AAAA, CLOUDFLARE_SECONDARY_AAAA)
    }

    private fun resolveViaDoH(
        hostname: String,
        endpoints: List<DohEndpoint> = orderedEndpoints()
    ): DohQueryResult {
        var sawNxDomain = false
        var hadTransientError = false
        for (endpoint in endpoints) {
            when (val res = queryDohEndpoint(endpoint, hostname)) {
                is DohQueryResult.Resolved -> return res
                DohQueryResult.NxDomain -> sawNxDomain = true
                DohQueryResult.Failed -> hadTransientError = true
            }
        }
        if (hadTransientError) {
            runCatching { dohPool.evictAll() }
            // Single transient retry across primary endpoint after connection eviction
            val retryRes = queryDohEndpoint(endpoints.first(), hostname)
            if (retryRes is DohQueryResult.Resolved) return retryRes
        }
        return if (sawNxDomain) DohQueryResult.NxDomain else DohQueryResult.Failed
    }

    private fun queryDohEndpoint(endpoint: DohEndpoint, hostname: String): DohQueryResult {
        return runCatching {
            val request = Request.Builder()
                .url(String.format(endpoint.urlTemplate, hostname))
                .header("Accept", endpoint.acceptHeader)
                .build()

            dohClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@runCatching DohQueryResult.Failed
                val bodyString = response.body?.string().orEmpty()
                parseDohJsonResponse(hostname, bodyString, endpoint.label)
            }
        }.onFailure {
            runCatching { Log.w(TAG, "${endpoint.label} failed for $hostname: ${it.message}") }
        }.getOrElse { DohQueryResult.Failed }
    }

    internal fun parseDohJsonResponse(
        hostname: String,
        bodyString: String,
        providerLabel: String = "DoH"
    ): DohQueryResult {
        if (bodyString.isBlank()) return DohQueryResult.Failed
        val json = runCatching { JsonParser.parseString(bodyString).asJsonObject }.getOrNull()
            ?: return DohQueryResult.Failed
        val status = json.get("Status")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
        if (status == 3) {
            return DohQueryResult.NxDomain
        }
        val answers = json.getAsJsonArray("Answer") ?: return DohQueryResult.Failed
        if (answers.size() == 0) return DohQueryResult.Failed

        val addresses = mutableListOf<InetAddress>()
        var minTtlSeconds = Long.MAX_VALUE
        for (i in 0 until answers.size()) {
            val elem = answers.get(i)
            if (!elem.isJsonObject) continue
            val record = elem.asJsonObject
            val type = record.get("type")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
            val ip = record.get("data")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
            val recordTtl = record.get("TTL")?.takeIf { it.isJsonPrimitive }?.asLong ?: 300L
            if ((type == 1 || type == 28) && ip.isNotBlank()) {
                runCatching {
                    val resolved = InetAddress.getByAddress(hostname, InetAddress.getByName(ip).address)
                    if (!Nat64Dns.isBlockedExternalAddress(resolved)) {
                        addresses.add(resolved)
                        if (recordTtl > 0L && recordTtl < minTtlSeconds) {
                            minTtlSeconds = recordTtl
                        }
                    }
                }
            }
        }
        if (addresses.isEmpty()) return DohQueryResult.Failed
        val ttlMs = if (minTtlSeconds == Long.MAX_VALUE) {
            DEFAULT_FALLBACK_TTL_MS
        } else {
            (minTtlSeconds * 1000L).coerceIn(MIN_TTL_MS, MAX_TTL_MS)
        }
        runCatching {
            Log.i(TAG, "Resolved $hostname via $providerLabel: ${addresses.map { it.hostAddress }} (ttl=${ttlMs / 1000}s)")
        }
        return DohQueryResult.Resolved(addresses, ttlMs)
    }

    internal fun clearCacheForTest() {
        dnsCache.clear()
        dualStackCache.clear()
        speedProbeOverrideForTest = null
    }
}
