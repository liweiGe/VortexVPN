package com.example.vpn

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap

/**
 * Resolves proxy server hostnames to literal IP addresses using Android's native OS DNS
 * resolver (netd / InetAddress) before passing configs into Xray-core (libgojni.so).
 *
 * This is critical on Android because Go's pure-Go DNS resolver inside gomobile cannot
 * read /etc/resolv.conf and fails with "[::1]:53: connection refused" when given raw
 * domain names in MeasureOutboundDelay, FetchTlsCertSha256, or outbound server addresses.
 */
object ServerAddressResolver {

    private data class CacheEntry(val ip: String, val expiresAtMs: Long)

    private const val CACHE_TTL_MS = 60_000L
    private val cache = ConcurrentHashMap<String, CacheEntry>()
    private val ipv4Regex = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")

    fun clearCache() {
        cache.clear()
    }

    fun isIpLiteral(host: String): Boolean {
        val h = host.trim().removePrefix("[").removeSuffix("]")
        return ipv4Regex.matches(h) || h.contains(":")
    }

    suspend fun resolveToIp(host: String, preferIpv6: Boolean = false): String = withContext(Dispatchers.IO) {
        val clean = host.trim().removePrefix("[").removeSuffix("]")
        if (clean.isEmpty() || isIpLiteral(clean)) {
            return@withContext clean
        }

        val cacheKey = "$clean:$preferIpv6"
        val now = System.currentTimeMillis()
        cache[cacheKey]?.takeIf { it.expiresAtMs > now }?.let { return@withContext it.ip }

        val resolved = runCatching {
            val all = InetAddress.getAllByName(clean)
            val preferred = if (preferIpv6) {
                all.firstOrNull { it is Inet6Address } ?: all.firstOrNull { it is Inet4Address }
            } else {
                all.firstOrNull { it is Inet4Address } ?: all.firstOrNull { it is Inet6Address }
            }
            preferred?.hostAddress?.substringBefore("%")
        }.getOrNull()

        if (!resolved.isNullOrBlank()) {
            cache[cacheKey] = CacheEntry(resolved, now + CACHE_TTL_MS)
            resolved
        } else {
            clean
        }
    }
}
