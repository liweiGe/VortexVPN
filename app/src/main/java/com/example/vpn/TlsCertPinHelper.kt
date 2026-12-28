package com.example.vpn

import com.example.data.local.ProxyNodeEntity
import com.example.data.model.ProxyProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import libv2ray.Libv2ray
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Resolves and caches peer TLS certificate SHA-256 fingerprints for nodes with
 * skip-cert-verify / allowInsecure enabled, as required by Xray-core v26's
 * pinnedPeerCertSha256 migration.
 */
object TlsCertPinHelper {

    private val certCache = ConcurrentHashMap<String, String>()
    private val sha256JsonRegex = Regex("\"sha256\"\\s*:\\s*\"([0-9a-fA-F:]+)\"")

    fun clearCache() {
        certCache.clear()
    }

    suspend fun resolvePinnedCertSha256(
        node: ProxyNodeEntity,
        resolvedServerIp: String = ""
    ): String = withContext(Dispatchers.IO) {
        if (!node.allowInsecure) return@withContext ""
        val protocol = ProxyProtocol.fromString(node.protocol)
        val usesTls = node.security.equals("tls", ignoreCase = true) ||
            protocol == ProxyProtocol.TROJAN ||
            protocol == ProxyProtocol.HYSTERIA2
        if (!usesTls) return@withContext ""

        val dialAddress = resolvedServerIp.ifBlank {
            ServerAddressResolver.resolveToIp(node.server)
        }
        val sni = XrayConfigBuilder.sanitizeSni(node.sni, node.host.ifBlank { node.server })
        val cacheKey = "$dialAddress:${node.port}:$sni:${protocol.name}"
        certCache[cacheKey]?.let { return@withContext it }

        // 1. Try native Libv2ray certificate fetcher using pre-resolved IP (avoids Go DNS failure on Android)
        val nativeSha = tryNativeFetch(dialAddress, node.port, sni, protocol == ProxyProtocol.HYSTERIA2)
        if (nativeSha.isNotBlank()) {
            certCache[cacheKey] = nativeSha
            return@withContext nativeSha
        }

        // 2. Fallback to JVM SSLSocket leaf certificate SHA-256 handshake
        if (protocol != ProxyProtocol.HYSTERIA2) {
            val jvmSha = tryJvmTlsFetch(dialAddress, node.port, sni)
            if (jvmSha.isNotBlank()) {
                certCache[cacheKey] = jvmSha
                return@withContext jvmSha
            }
        }

        ""
    }

    private fun tryNativeFetch(dialAddress: String, port: Int, sni: String, isQuic: Boolean): String {
        return try {
            val escapedHost = dialAddress.replace("\"", "\\\"")
            val escapedSni = sni.replace("\"", "\\\"")
            val reqJson = """{"address":"$escapedHost","port":$port,"serverName":"$escapedSni","timeoutMs":5000}"""
            val resp = if (isQuic) {
                Libv2ray.fetchQuicCertSha256(reqJson)
            } else {
                Libv2ray.fetchTlsCertSha256(reqJson)
            }
            val match = sha256JsonRegex.find(resp.orEmpty())
            match?.groupValues?.getOrNull(1)?.replace(":", "")?.lowercase().orEmpty()
        } catch (_: Throwable) {
            ""
        }
    }

    private fun tryJvmTlsFetch(dialAddress: String, port: Int, sni: String): String {
        var sslSocket: SSLSocket? = null
        return try {
            val trustAll = arrayOf<TrustManager>(
                object : X509TrustManager {
                    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
                    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
                    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
                }
            )
            val sslContext = SSLContext.getInstance("TLS").apply {
                init(null, trustAll, SecureRandom())
            }
            sslSocket = sslContext.socketFactory.createSocket() as SSLSocket
            sslSocket.soTimeout = 5000
            if (sni.isNotBlank() && !ServerAddressResolver.isIpLiteral(sni)) {
                runCatching {
                    val params = sslSocket.sslParameters
                    params.serverNames = listOf(javax.net.ssl.SNIHostName(sni))
                    sslSocket.sslParameters = params
                }
            }
            sslSocket.connect(InetSocketAddress(dialAddress, port), 5000)
            sslSocket.startHandshake()
            val leaf = sslSocket.session.peerCertificates.firstOrNull() ?: return ""
            val digest = MessageDigest.getInstance("SHA-256").digest(leaf.encoded)
            digest.joinToString("") { "%02x".format(it) }
        } catch (_: Throwable) {
            ""
        } finally {
            runCatching { sslSocket?.close() }
        }
    }
}
