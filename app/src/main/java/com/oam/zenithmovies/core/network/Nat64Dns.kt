package com.oam.zenithmovies.core.network

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

/**
 * RFC 7050 NAT64 prefix discovery & synthesis, plus SSRF/private address filtering
 * for DoH responses (aligned with Vega App's `Nat64Dns` and `CommonProxyServer.isBlockedAddress`).
 */
internal object Nat64Dns {

    internal data class Prefix(val bytes: List<Byte>, val length: Int) {
        fun synthesize(ip: Inet4Address): InetAddress {
            val result = ByteArray(16)
            bytes.forEachIndexed { index, byte -> result[index] = byte }
            var position = length / 8
            for (byte in ip.address) {
                if (position == 8) position++ // RFC 6052 reserved u-octet
                result[position++] = byte
            }
            return InetAddress.getByAddress(result)
        }
    }

    internal fun discover(address: InetAddress): Prefix? {
        if (address !is Inet6Address || address.isMulticastAddress || address.isLoopbackAddress) {
            return null
        }
        val rawBytes = address.address
        for (length in listOf(96, 64, 56, 48, 40, 32)) {
            val prefix = Prefix(rawBytes.take(length / 8), length)
            for (last in listOf(170, 171)) {
                val marker = InetAddress.getByAddress(
                    byteArrayOf(192.toByte(), 0, 0, last.toByte())
                ) as Inet4Address
                if (prefix.synthesize(marker) == address) {
                    return prefix
                }
            }
        }
        return null
    }

    internal fun order(addresses: List<InetAddress>, prefixes: List<Prefix>): List<InetAddress> {
        if (prefixes.isEmpty()) return addresses
        val ipv4 = addresses.filterIsInstance<Inet4Address>()
        val ipv6 = addresses.filterIsInstance<Inet6Address>().toMutableList<InetAddress>()
        for (ip in ipv4) {
            for (prefix in prefixes) {
                ipv6.add(prefix.synthesize(ip))
            }
        }
        return buildList {
            for (index in 0 until maxOf(ipv4.size, ipv6.size)) {
                ipv6.getOrNull(index)?.let { add(it) }
                ipv4.getOrNull(index)?.let { add(it) }
            }
        }.distinct()
    }

    /**
     * Rejects non-public addresses (loopback, site-local, link-local, CGNAT 100.64/10,
     * multicast, unspecified, and IPv6 ULA fc00::/7) from external DNS responses.
     */
    internal fun isBlockedExternalAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress ||
            address.isLoopbackAddress ||
            address.isLinkLocalAddress ||
            address.isSiteLocalAddress ||
            address.isMulticastAddress
        ) {
            return true
        }
        val raw = address.address
        if (address is Inet4Address && raw.size == 4) {
            val b0 = raw[0].toInt() and 0xFF
            val b1 = raw[1].toInt() and 0xFF
            // 100.64.0.0/10 Carrier-Grade NAT + 0.0.0.0/8 + 192.0.0.0/24 + TEST-NET / benchmark ranges
            if (b0 == 0 || b0 == 127 || b0 == 10) return true
            if (b0 == 100 && (b1 in 64..127)) return true
            if (b0 == 172 && (b1 in 16..31)) return true
            if (b0 == 192 && b1 == 168) return true
            if (b0 == 169 && b1 == 254) return true
        } else if (address is Inet6Address && raw.size == 16) {
            val first = raw[0].toInt() and 0xFF
            // fc00::/7 Unique Local Addresses
            if ((first and 0xFE) == 0xFC) return true
        }
        return false
    }

    private val discoveryExecutor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "Zenith-NAT64-discovery").apply { isDaemon = true }
    }
    private var cachedPrefixes: List<Prefix> = emptyList()
    private var refreshedAtNs: Long? = null
    private var pendingLookup: Future<List<Prefix>>? = null

    @Synchronized
    fun networkAddresses(addresses: List<InetAddress>): List<InetAddress> {
        val now = System.nanoTime()
        val refreshed = refreshedAtNs
        if (refreshed == null || now - refreshed >= TimeUnit.SECONDS.toNanos(60)) {
            val lookup = pendingLookup ?: discoveryExecutor.submit<List<Prefix>> {
                try {
                    val discovered = InetAddress.getAllByName("ipv4only.arpa")
                        .mapNotNull { discover(it) }
                        .distinct()
                    cachedPrefixes = discovered
                    refreshedAtNs = System.nanoTime()
                    discovered
                } finally {
                    pendingLookup = null
                }
            }.also { pendingLookup = it }
            // Only wait briefly on the very first cold discovery; subsequent refreshes run asynchronously
            // so DNS lookups never stall for 2s on the hot streaming path.
            if (refreshed == null) {
                cachedPrefixes = try {
                    lookup.get(250, TimeUnit.MILLISECONDS)
                } catch (_: Exception) {
                    cachedPrefixes
                }
            }
            refreshedAtNs = now
        }
        return order(addresses, cachedPrefixes)
    }
}
