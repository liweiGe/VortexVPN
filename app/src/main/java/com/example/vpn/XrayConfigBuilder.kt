package com.example.vpn

import com.example.data.local.ProxyNodeEntity
import com.example.data.model.ProxyProtocol
import com.example.data.model.RoutingMode
import com.example.data.model.VpnSettings

/**
 * Generates Xray-core v26.12+ compliant JSON configurations using:
 * - Flat outbound settings ("address", "port", "id"/"password" directly in "settings")
 * - pinnedPeerCertSha256 (replacing removed allowInsecure in Xray-core v26)
 * - Native TUN inbound (protocol = "tun") bound to Android VpnService's TUN fd
 */
object XrayConfigBuilder {

    fun buildTunConfig(
        node: ProxyNodeEntity,
        settings: VpnSettings,
        resolvedServerIp: String = "",
        pinnedPeerCertSha256: String = "",
        includeTunInbound: Boolean = true,
        socksPort: Int = 10808
    ): String {
        val inbounds = mutableListOf<Map<String, Any?>>()

        inbounds.add(
            linkedMapOf(
                "tag" to "socks",
                "listen" to "127.0.0.1",
                "port" to socksPort,
                "protocol" to "socks",
                "settings" to linkedMapOf(
                    "auth" to "noauth",
                    "udp" to true,
                    "userLevel" to 8
                ),
                "sniffing" to linkedMapOf(
                    "enabled" to true,
                    "destOverride" to listOf("http", "tls", "quic")
                )
            )
        )

        if (includeTunInbound) {
            inbounds.add(
                linkedMapOf(
                    "tag" to "tun",
                    "protocol" to "tun",
                    "settings" to linkedMapOf(
                        "name" to "xray0",
                        "MTU" to settings.mtu.coerceIn(1280, 1500),
                        "userLevel" to 8
                    ),
                    "sniffing" to linkedMapOf(
                        "enabled" to true,
                        "destOverride" to listOf("http", "tls", "quic")
                    )
                )
            )
        }

        val proxyOutbound = buildProxyOutbound(node, resolvedServerIp, pinnedPeerCertSha256)
        val directOutbound = linkedMapOf<String, Any?>(
            "tag" to "direct",
            "protocol" to "freedom",
            "settings" to linkedMapOf("domainStrategy" to "UseIP")
        )
        val blockOutbound = linkedMapOf<String, Any?>(
            "tag" to "block",
            "protocol" to "blackhole"
        )

        val rules = mutableListOf<Map<String, Any?>>()
        if (settings.routingMode != RoutingMode.GLOBAL) {
            rules.add(
                linkedMapOf(
                    "type" to "field",
                    "ip" to listOf(
                        "10.0.0.0/8",
                        "127.0.0.0/8",
                        "169.254.0.0/16",
                        "172.16.0.0/12",
                        "192.168.0.0/16",
                        "224.0.0.0/4",
                        "fc00::/7",
                        "fe80::/10"
                    ),
                    "outboundTag" to "direct"
                )
            )
        }

        // Route all DNS port 53 traffic through proxy to prevent DNS pollution for blocked domains
        rules.add(
            linkedMapOf(
                "type" to "field",
                "port" to "53",
                "outboundTag" to "proxy"
            )
        )

        val dnsServers = listOf(
            settings.dnsServer.ifBlank { "1.1.1.1" },
            "8.8.8.8"
        ).distinct()

        val root = linkedMapOf<String, Any?>(
            "stats" to emptyMap<String, Any?>(),
            "log" to linkedMapOf("loglevel" to "warning"),
            "policy" to linkedMapOf(
                "levels" to linkedMapOf(
                    "8" to linkedMapOf(
                        "handshake" to 6,
                        "connIdle" to 300,
                        "uplinkOnly" to 1,
                        "downlinkOnly" to 1
                    )
                ),
                "system" to linkedMapOf(
                    "statsOutboundUplink" to true,
                    "statsOutboundDownlink" to true
                )
            ),
            "dns" to linkedMapOf(
                "servers" to dnsServers,
                "queryStrategy" to if (settings.ipv6Enabled) "UseIP" else "UseIPv4"
            ),
            "inbounds" to inbounds,
            "outbounds" to listOf(proxyOutbound, directOutbound, blockOutbound),
            "routing" to linkedMapOf(
                "domainStrategy" to "AsIs",
                "rules" to rules
            )
        )

        return toJson(root)
    }

    /**
     * Minimal outbound-only configuration for Libv2ray.measureOutboundDelay().
     */
    fun buildOutboundTestConfig(
        node: ProxyNodeEntity,
        resolvedServerIp: String = "",
        pinnedPeerCertSha256: String = ""
    ): String {
        val root = linkedMapOf<String, Any?>(
            "log" to linkedMapOf("loglevel" to "none"),
            "outbounds" to listOf(
                buildProxyOutbound(node, resolvedServerIp, pinnedPeerCertSha256),
                linkedMapOf("tag" to "direct", "protocol" to "freedom")
            )
        )
        return toJson(root)
    }

    private fun buildProxyOutbound(
        node: ProxyNodeEntity,
        resolvedServerIp: String,
        pinnedPeerCertSha256: String
    ): Map<String, Any?> {
        val protocol = ProxyProtocol.fromString(node.protocol)
        val dialAddress = resolvedServerIp.ifBlank { node.server }
        val outbound = linkedMapOf<String, Any?>(
            "tag" to "proxy"
        )

        when (protocol) {
            ProxyProtocol.VLESS -> {
                outbound["protocol"] = "vless"
                val settings = linkedMapOf<String, Any?>(
                    "address" to dialAddress,
                    "port" to node.port,
                    "id" to node.credential,
                    "encryption" to node.method.ifBlank { "none" },
                    "level" to 8
                )
                if (node.flow.isNotBlank()) {
                    settings["flow"] = node.flow
                }
                outbound["settings"] = settings
                outbound["streamSettings"] = buildStreamSettings(node, defaultTls = false, pinnedPeerCertSha256 = pinnedPeerCertSha256)
            }

            ProxyProtocol.TROJAN -> {
                outbound["protocol"] = "trojan"
                val settings = linkedMapOf<String, Any?>(
                    "address" to dialAddress,
                    "port" to node.port,
                    "password" to node.credential,
                    "level" to 8
                )
                if (node.flow.isNotBlank()) {
                    settings["flow"] = node.flow
                }
                outbound["settings"] = settings
                outbound["streamSettings"] = buildStreamSettings(node, defaultTls = true, pinnedPeerCertSha256 = pinnedPeerCertSha256)
            }

            ProxyProtocol.VMESS -> {
                outbound["protocol"] = "vmess"
                outbound["settings"] = linkedMapOf(
                    "address" to dialAddress,
                    "port" to node.port,
                    "id" to node.credential,
                    "security" to node.method.ifBlank { "auto" },
                    "level" to 8
                )
                outbound["streamSettings"] = buildStreamSettings(node, defaultTls = false, pinnedPeerCertSha256 = pinnedPeerCertSha256)
            }

            ProxyProtocol.SHADOWSOCKS -> {
                outbound["protocol"] = "shadowsocks"
                outbound["settings"] = linkedMapOf(
                    "address" to dialAddress,
                    "port" to node.port,
                    "method" to node.method.ifBlank { "chacha20-ietf-poly1305" },
                    "password" to node.credential,
                    "level" to 8
                )
                outbound["streamSettings"] = linkedMapOf("network" to "tcp")
            }

            ProxyProtocol.HYSTERIA2 -> {
                outbound["protocol"] = "hysteria"
                outbound["settings"] = linkedMapOf(
                    "version" to 2,
                    "address" to dialAddress,
                    "port" to node.port
                )
                val tls = linkedMapOf<String, Any?>(
                    "alpn" to listOf("h3")
                )
                val cleanSni = sanitizeSni(node.sni, node.server)
                if (cleanSni.isNotBlank()) tls["serverName"] = cleanSni
                if (pinnedPeerCertSha256.isNotBlank()) {
                    tls["pinnedPeerCertSha256"] = pinnedPeerCertSha256
                }
                outbound["streamSettings"] = linkedMapOf(
                    "network" to "hysteria",
                    "security" to "tls",
                    "tlsSettings" to tls,
                    "hysteriaSettings" to linkedMapOf(
                        "version" to 2,
                        "auth" to node.credential
                    )
                )
            }

            ProxyProtocol.SOCKS5 -> {
                outbound["protocol"] = "socks"
                val settings = linkedMapOf<String, Any?>(
                    "address" to dialAddress,
                    "port" to node.port,
                    "level" to 8
                )
                if (node.username.isNotBlank()) {
                    settings["user"] = node.username
                    settings["pass"] = node.credential
                }
                outbound["settings"] = settings
            }

            ProxyProtocol.HTTP, ProxyProtocol.UNKNOWN -> {
                outbound["protocol"] = "http"
                val settings = linkedMapOf<String, Any?>(
                    "address" to dialAddress,
                    "port" to node.port,
                    "level" to 8
                )
                if (node.username.isNotBlank()) {
                    settings["user"] = node.username
                    settings["pass"] = node.credential
                }
                outbound["settings"] = settings
            }
        }

        return outbound
    }

    private fun buildStreamSettings(
        node: ProxyNodeEntity,
        defaultTls: Boolean,
        pinnedPeerCertSha256: String
    ): Map<String, Any?> {
        val rawNet = node.transport.trim().lowercase().ifEmpty { "tcp" }
        val network = when (rawNet) {
            "tcp", "raw" -> "tcp"
            "ws", "websocket" -> "ws"
            "grpc" -> "grpc"
            "httpupgrade" -> "httpupgrade"
            "xhttp", "splithttp" -> "xhttp"
            "h2", "http" -> "http"
            else -> "tcp"
        }

        val stream = linkedMapOf<String, Any?>(
            "network" to network
        )

        val secLower = node.security.trim().lowercase()
        val effectiveSec = when {
            secLower == "reality" || node.publicKey.isNotBlank() -> "reality"
            secLower == "tls" || defaultTls -> "tls"
            else -> "none"
        }

        if (effectiveSec != "none") {
            stream["security"] = effectiveSec
        }

        val cleanSni = sanitizeSni(node.sni, node.host.ifBlank { node.server })

        when (effectiveSec) {
            "tls" -> {
                val tlsSettings = linkedMapOf<String, Any?>()
                if (cleanSni.isNotBlank()) {
                    tlsSettings["serverName"] = cleanSni
                }
                if (pinnedPeerCertSha256.isNotBlank()) {
                    tlsSettings["pinnedPeerCertSha256"] = pinnedPeerCertSha256
                }
                val fp = node.fingerprint.trim().ifEmpty {
                    if (node.flow.contains("vision", ignoreCase = true)) "chrome" else ""
                }
                if (fp.isNotBlank()) {
                    tlsSettings["fingerprint"] = fp
                }
                if (node.alpn.isNotBlank()) {
                    val alpnList = node.alpn.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                    if (alpnList.isNotEmpty()) tlsSettings["alpn"] = alpnList
                }
                stream["tlsSettings"] = tlsSettings
            }
            "reality" -> {
                val realitySettings = linkedMapOf<String, Any?>(
                    "publicKey" to node.publicKey,
                    "shortId" to node.shortId,
                    "fingerprint" to node.fingerprint.ifBlank { "chrome" }
                )
                if (cleanSni.isNotBlank()) {
                    realitySettings["serverName"] = cleanSni
                }
                stream["realitySettings"] = realitySettings
            }
        }

        when (network) {
            "ws" -> {
                val wsSettings = linkedMapOf<String, Any?>(
                    "path" to node.path.ifBlank { "/" }
                )
                val wsHost = node.host.ifBlank { cleanSni }
                if (wsHost.isNotBlank()) {
                    wsSettings["headers"] = linkedMapOf("Host" to wsHost)
                }
                stream["wsSettings"] = wsSettings
            }
            "grpc" -> {
                stream["grpcSettings"] = linkedMapOf(
                    "serviceName" to node.path.removePrefix("/")
                )
            }
            "httpupgrade" -> {
                val huSettings = linkedMapOf<String, Any?>(
                    "path" to node.path.ifBlank { "/" }
                )
                val huHost = node.host.ifBlank { cleanSni }
                if (huHost.isNotBlank()) huSettings["host"] = huHost
                stream["httpupgradeSettings"] = huSettings
            }
            "xhttp" -> {
                val xSettings = linkedMapOf<String, Any?>(
                    "path" to node.path.ifBlank { "/" }
                )
                val xHost = node.host.ifBlank { cleanSni }
                if (xHost.isNotBlank()) xSettings["host"] = xHost
                stream["xhttpSettings"] = xSettings
            }
        }

        return stream
    }

    internal fun sanitizeSni(sni: String, fallback: String): String {
        val cleaned = sni.trim()
        if (cleaned.isEmpty() || cleaned == "0.0.0.0") {
            return if (fallback != "0.0.0.0") fallback.trim() else ""
        }
        return cleaned
    }

    private fun toJson(value: Any?): String = when (value) {
        null -> "null"
        is Boolean, is Number -> value.toString()
        is String -> "\"${escapeJson(value)}\""
        is Map<*, *> -> value.entries.joinToString(prefix = "{", postfix = "}") { (k, v) ->
            "\"${escapeJson(k.toString())}\":${toJson(v)}"
        }
        is Iterable<*> -> value.joinToString(prefix = "[", postfix = "]") { toJson(it) }
        else -> "\"${escapeJson(value.toString())}\""
    }

    private fun escapeJson(s: String): String {
        val sb = StringBuilder(s.length + 8)
        for (ch in s) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) {
                    sb.append(String.format("\\u%04x", ch.code))
                } else {
                    sb.append(ch)
                }
            }
        }
        return sb.toString()
    }
}
