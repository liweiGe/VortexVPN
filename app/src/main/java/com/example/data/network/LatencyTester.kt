package com.example.data.network

import android.content.Context
import com.example.data.local.ProxyNodeEntity
import com.example.data.model.LogLevel
import com.example.vpn.ServerAddressResolver
import com.example.vpn.TlsCertPinHelper
import com.example.vpn.VortexVpnService
import com.example.vpn.VpnRuntimeBus
import com.example.vpn.XrayConfigBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import libv2ray.Libv2ray
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Measures real end-to-end proxy latency to Google (generate_204) via Xray-core
 * Libv2ray.measureOutboundDelay(). Pre-resolves domain addresses using Android's
 * native DNS resolver so libgojni.so never fails on missing /etc/resolv.conf.
 */
class LatencyTester(
    private val appContext: Context? = null,
    private val timeoutMs: Int = 3500,
    maxConcurrency: Int = 6
) {
    private val semaphore = Semaphore(maxConcurrency)

    suspend fun measureRealProxyDelay(node: ProxyNodeEntity): Int = withContext(Dispatchers.IO) {
        if (node.server.isBlank() || node.port !in 1..65535) {
            return@withContext ProxyNodeEntity.LATENCY_TIMEOUT
        }
        semaphore.withPermit {
            val resolvedIp = ServerAddressResolver.resolveToIp(node.server)

            if (appContext != null) {
                try {
                    VortexVpnService.ensureCoreEnvInitialized(appContext)
                    val pinnedSha256 = if (node.allowInsecure) {
                        TlsCertPinHelper.resolvePinnedCertSha256(node, resolvedIp)
                    } else {
                        ""
                    }
                    val configJson = XrayConfigBuilder.buildOutboundTestConfig(
                        node = node,
                        resolvedServerIp = resolvedIp,
                        pinnedPeerCertSha256 = pinnedSha256
                    )
                    val delayMs = Libv2ray.measureOutboundDelay(
                        configJson,
                        VortexVpnService.GOOGLE_CHECK_URL
                    )
                    return@withPermit if (delayMs > 0L) {
                        delayMs.toInt()
                    } else {
                        ProxyNodeEntity.LATENCY_TIMEOUT
                    }
                } catch (_: UnsatisfiedLinkError) {
                    // Fallback to TCP ping in pure JVM unit tests where Android .so is absent
                } catch (e: Throwable) {
                    if (node.allowInsecure) {
                        TlsCertPinHelper.invalidate(resolvedIp, node.port)
                        TlsCertPinHelper.invalidate(node.server, node.port)
                    }
                    VpnRuntimeBus.appendLog(
                        LogLevel.WARN,
                        "PING",
                        "${node.name} 测速失败 ($resolvedIp:${node.port}): ${e.message ?: "超时"}"
                    )
                    return@withPermit ProxyNodeEntity.LATENCY_TIMEOUT
                }
            }
            measureTcpSocket(resolvedIp, node.port)
        }
    }

    private fun measureTcpSocket(host: String, port: Int): Int {
        val socket = Socket()
        return try {
            val startNs = System.nanoTime()
            socket.connect(InetSocketAddress(host, port), timeoutMs)
            ((System.nanoTime() - startNs) / 1_000_000L).toInt().coerceAtLeast(1)
        } catch (_: Exception) {
            ProxyNodeEntity.LATENCY_TIMEOUT
        } finally {
            runCatching { socket.close() }
        }
    }

    suspend fun measureBatch(
        nodes: List<ProxyNodeEntity>,
        onNodeMeasured: suspend (nodeId: Long, latencyMs: Int) -> Unit
    ) = coroutineScope {
        nodes.map { node ->
            async {
                val rtt = measureRealProxyDelay(node)
                onNodeMeasured(node.id, rtt)
            }
        }.awaitAll()
    }
}
