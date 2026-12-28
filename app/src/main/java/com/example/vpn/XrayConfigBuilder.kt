package com.example.vpn

import com.example.data.local.ProxyNodeEntity
import com.example.data.model.ProxyProtocol
import com.example.data.model.RoutingMode
import com.example.data.model.VpnSettings

/**
 * Generates Xray-core v26.12+ compliant JSON configurations featuring:
 * - Flat outbound settings ("address", "port", "id"/"password" directly in "settings")
 * - pinnedPeerCertSha256 (replacing removed allowInsecure in Xray-core v26)
 * - Native TUN inbound bound to Android VpnService's TUN fd
 * - Genuine domestic/overseas smart split routing (geosite:cn/geoip:cn when installed,
 *   plus built-in CN direct + Google/AI force-proxy + split-horizon DNS fallback)
 * - Full RFC1918 + CGNAT (100.64.0.0/10) + Link-Local + Multicast bypass
 */
object XrayConfigBuilder {

    /**
     * All public IPv4 ranges excluding:
     * - 0.0.0.0/8 (this network)
     * - 10.0.0.0/8 (RFC1918)
     * - 100.64.0.0/10 (Carrier-Grade NAT / CGNAT)
     * - 127.0.0.0/8 (loopback)
     * - 169.254.0.0/16 (link-local)
     * - 172.16.0.0/12 (RFC1918)
     * - 192.168.0.0/16 (RFC1918)
     * - 224.0.0.0/3 (multicast & reserved)
     */
    val PUBLIC_NON_LAN_IPV4_ROUTES: List<Pair<String, Int>> = listOf(
        "1.0.0.0" to 8,
        "2.0.0.0" to 7,
        "4.0.0.0" to 6,
        "8.0.0.0" to 7,
        "11.0.0.0" to 8,
        "12.0.0.0" to 6,
        "16.0.0.0" to 4,
        "32.0.0.0" to 3,
        "64.0.0.0" to 3,
        "96.0.0.0" to 6,
        "100.0.0.0" to 10,
        "100.128.0.0" to 9,
        "101.0.0.0" to 8,
        "102.0.0.0" to 7,
        "104.0.0.0" to 5,
        "112.0.0.0" to 5,
        "120.0.0.0" to 6,
        "124.0.0.0" to 7,
        "126.0.0.0" to 8,
        "128.0.0.0" to 3,
        "160.0.0.0" to 5,
        "168.0.0.0" to 8,
        "169.0.0.0" to 9,
        "169.128.0.0" to 10,
        "169.192.0.0" to 11,
        "169.224.0.0" to 12,
        "169.240.0.0" to 13,
        "169.248.0.0" to 14,
        "169.252.0.0" to 15,
        "169.255.0.0" to 16,
        "170.0.0.0" to 7,
        "172.0.0.0" to 12,
        "172.32.0.0" to 11,
        "172.64.0.0" to 10,
        "172.128.0.0" to 9,
        "173.0.0.0" to 8,
        "174.0.0.0" to 7,
        "176.0.0.0" to 4,
        "192.0.0.0" to 9,
        "192.128.0.0" to 11,
        "192.160.0.0" to 13,
        "192.169.0.0" to 16,
        "192.170.0.0" to 15,
        "192.172.0.0" to 14,
        "192.176.0.0" to 12,
        "192.192.0.0" to 10,
        "193.0.0.0" to 8,
        "194.0.0.0" to 7,
        "196.0.0.0" to 6,
        "200.0.0.0" to 5,
        "208.0.0.0" to 4
    )

    private val PRIVATE_AND_CGNAT_CIDRS = listOf(
        "10.0.0.0/8",
        "100.64.0.0/10",
        "127.0.0.0/8",
        "169.254.0.0/16",
        "172.16.0.0/12",
        "192.168.0.0/16",
        "224.0.0.0/4",
        "fc00::/7",
        "fe80::/10"
    )

    private val GOOGLE_AND_GLOBAL_FORCE_PROXY_DOMAINS = listOf(
        "domain:google.com",
        "domain:google.com.hk",
        "domain:google.com.tw",
        "domain:google.co.jp",
        "domain:googleapis.com",
        "domain:gstatic.com",
        "domain:googleusercontent.com",
        "domain:googlevideo.com",
        "domain:googleadservices.com",
        "domain:googlesyndication.com",
        "domain:youtube.com",
        "domain:youtu.be",
        "domain:ytimg.com",
        "domain:ggpht.com",
        "domain:gvt1.com",
        "domain:gvt2.com",
        "domain:gvt3.com",
        "domain:android.com",
        "domain:gmail.com",
        "domain:withgoogle.com",
        "domain:deepmind.com",
        "domain:gemini.google.com",
        "domain:aistudio.google.com",
        "domain:firebaseio.com",
        "domain:openai.com",
        "domain:chatgpt.com",
        "domain:anthropic.com",
        "domain:claude.ai",
        "domain:github.com",
        "domain:githubusercontent.com",
        "domain:x.com",
        "domain:twitter.com",
        "domain:t.me",
        "domain:telegram.org",
        "domain:wikipedia.org",
        "domain:cloudflare.com"
    )

    private val BUILTIN_CN_DIRECT_DOMAINS = listOf(
        "domain:cn",
        "domain:qq.com",
        "domain:wechat.com",
        "domain:weixin.qq.com",
        "domain:qpic.cn",
        "domain:qlogo.cn",
        "domain:tencent.com",
        "domain:gtimg.com",
        "domain:myqcloud.com",
        "domain:taobao.com",
        "domain:tmall.com",
        "domain:alipay.com",
        "domain:alipayobjects.com",
        "domain:alicdn.com",
        "domain:aliyun.com",
        "domain:aliyuncs.com",
        "domain:amap.com",
        "domain:autonavi.com",
        "domain:baidu.com",
        "domain:bdstatic.com",
        "domain:bdimg.com",
        "domain:bilibili.com",
        "domain:bilivideo.com",
        "domain:hdslb.com",
        "domain:douyin.com",
        "domain:douyincdn.com",
        "domain:bytedance.com",
        "domain:byteimg.com",
        "domain:toutiao.com",
        "domain:jd.com",
        "domain:360buyimg.com",
        "domain:meituan.com",
        "domain:meituan.net",
        "domain:dianping.com",
        "domain:weibo.com",
        "domain:sinaimg.cn",
        "domain:163.com",
        "domain:126.net",
        "domain:netease.com",
        "domain:pinduoduo.com",
        "domain:yangkeduo.com",
        "domain:xiaohongshu.com",
        "domain:xhscdn.com",
        "domain:zhihu.com",
        "domain:zhimg.com",
        "domain:mi.com",
        "domain:xiaomi.com",
        "domain:miui.com",
        "domain:huawei.com",
        "domain:hicloud.com",
        "domain:heytap.com",
        "domain:oppomobile.com",
        "domain:vivo.com",
        "domain:cmbchina.com",
        "domain:ccb.com",
        "domain:icbc.com.cn",
        "domain:abchina.com",
        "domain:12306.cn",
        "domain:ctrip.com",
        "domain:ele.me",
        "domain:feishu.cn",
        "domain:dingtalk.com",
        "domain:csdn.net",
        "domain:gitee.com"
    )

    private val CN_DNS_ADDRESSES = setOf("223.5.5.5", "223.6.6.6", "119.29.29.29", "114.114.114.114")

    fun buildTunConfig(
        node: ProxyNodeEntity,
        settings: VpnSettings,
        resolvedServerIp: String = "",
        pinnedPeerCertSha256: String = "",
        includeTunInbound: Boolean = true,
        hasGeoAssets: Boolean = false,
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
                    "destOverride" to listOf("http", "tls", "quic"),
                    "routeOnly" to false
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
                        "destOverride" to listOf("http", "tls", "quic"),
                        "routeOnly" to false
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
        val dnsOutbound = linkedMapOf<String, Any?>(
            "tag" to "dns-out",
            "protocol" to "dns"
        )

        val domesticDns = settings.domesticDnsServer.trim().ifEmpty { "223.5.5.5" }
        val configuredDns = settings.dnsServer.trim().ifEmpty { "1.1.1.1" }
        val overseasDns = if (settings.routingMode == RoutingMode.RULE && configuredDns in CN_DNS_ADDRESSES) {
            "1.1.1.1"
        } else {
            configuredDns
        }

        val dnsConfig = buildDnsConfig(
            routingMode = settings.routingMode,
            overseasDns = overseasDns,
            domesticDns = domesticDns,
            ipv6Enabled = settings.ipv6Enabled,
            hasGeoAssets = hasGeoAssets
        )

        val routingConfig = buildRoutingConfig(
            routingMode = settings.routingMode,
            overseasDns = overseasDns,
            domesticDns = domesticDns,
            hasGeoAssets = hasGeoAssets
        )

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
            "dns" to dnsConfig,
            "inbounds" to inbounds,
            "outbounds" to listOf(proxyOutbound, directOutbound, blockOutbound, dnsOutbound),
            "routing" to routingConfig
        )

        return toJson(root)
    }

    private fun buildDnsConfig(
        routingMode: RoutingMode,
        overseasDns: String,
        domesticDns: String,
        ipv6Enabled: Boolean,
        hasGeoAssets: Boolean
    ): Map<String, Any?> {
        val queryStrategy = if (ipv6Enabled) "UseIP" else "UseIPv4"
        if (routingMode != RoutingMode.RULE) {
            val servers = listOf(overseasDns, "8.8.8.8").distinct()
            return linkedMapOf(
                "servers" to servers,
                "queryStrategy" to queryStrategy
            )
        }

        // Split-horizon DNS: CN domains resolve directly via domestic DNS; Google & overseas resolve via proxy DNS
        val cnDnsDomains = if (hasGeoAssets) {
            listOf("geosite:cn", "geosite:private") + BUILTIN_CN_DIRECT_DOMAINS
        } else {
            BUILTIN_CN_DIRECT_DOMAINS
        }
        val proxyDnsDomains = if (hasGeoAssets) {
            listOf("geosite:google", "geosite:geolocation-!cn") + GOOGLE_AND_GLOBAL_FORCE_PROXY_DOMAINS
        } else {
            GOOGLE_AND_GLOBAL_FORCE_PROXY_DOMAINS
        }

        val domesticEntry = linkedMapOf<String, Any?>(
            "address" to domesticDns,
            "port" to 53,
            "domains" to cnDnsDomains.distinct(),
            "skipFallback" to true
        ).apply {
            if (hasGeoAssets) {
                put("expectIPs", listOf("geoip:cn"))
            }
        }

        val overseasEntry = linkedMapOf<String, Any?>(
            "address" to overseasDns,
            "port" to 53,
            "domains" to proxyDnsDomains.distinct()
        )

        return linkedMapOf(
            "servers" to listOf(
                overseasEntry,
                domesticEntry,
                overseasDns,
                "8.8.8.8"
            ),
            "queryStrategy" to queryStrategy
        )
    }

    private fun buildRoutingConfig(
        routingMode: RoutingMode,
        overseasDns: String,
        domesticDns: String,
        hasGeoAssets: Boolean
    ): Map<String, Any?> {
        val rules = mutableListOf<Map<String, Any?>>()

        when (routingMode) {
            RoutingMode.GLOBAL -> {
                rules.add(
                    linkedMapOf(
                        "type" to "field",
                        "inboundTag" to listOf("tun"),
                        "port" to "53",
                        "outboundTag" to "proxy"
                    )
                )
            }

            RoutingMode.BYPASS_LAN -> {
                rules.add(
                    linkedMapOf(
                        "type" to "field",
                        "ip" to PRIVATE_AND_CGNAT_CIDRS,
                        "outboundTag" to "direct"
                    )
                )
                rules.add(
                    linkedMapOf(
                        "type" to "field",
                        "port" to "53",
                        "outboundTag" to "proxy"
                    )
                )
            }

            RoutingMode.RULE -> {
                // 1. Intercept TUN DNS queries and dispatch into Xray split-horizon DNS engine
                rules.add(
                    linkedMapOf(
                        "type" to "field",
                        "inboundTag" to listOf("tun"),
                        "port" to "53",
                        "outboundTag" to "dns-out"
                    )
                )

                // 2. Route domestic DNS upstream queries direct, overseas DNS upstream queries through proxy
                rules.add(
                    linkedMapOf(
                        "type" to "field",
                        "ip" to listOf(domesticDns, "223.5.5.5", "119.29.29.29").distinct(),
                        "port" to "53",
                        "outboundTag" to "direct"
                    )
                )
                rules.add(
                    linkedMapOf(
                        "type" to "field",
                        "ip" to listOf(overseasDns, "1.1.1.1", "8.8.8.8", "9.9.9.9").distinct(),
                        "port" to "53",
                        "outboundTag" to "proxy"
                    )
                )

                // 3. Force Google Suite & global AI domains through proxy (prevents accidental CN leak / 送中)
                val forceProxyDomains = if (hasGeoAssets) {
                    listOf("geosite:google", "geosite:geolocation-!cn") + GOOGLE_AND_GLOBAL_FORCE_PROXY_DOMAINS
                } else {
                    GOOGLE_AND_GLOBAL_FORCE_PROXY_DOMAINS
                }
                rules.add(
                    linkedMapOf(
                        "type" to "field",
                        "domain" to forceProxyDomains.distinct(),
                        "outboundTag" to "proxy"
                    )
                )

                // 4. Bypass private/LAN/CGNAT CIDRs & CN domestic domains directly
                rules.add(
                    linkedMapOf(
                        "type" to "field",
                        "ip" to PRIVATE_AND_CGNAT_CIDRS,
                        "outboundTag" to "direct"
                    )
                )

                val directDomains = if (hasGeoAssets) {
                    listOf("geosite:private", "geosite:cn") + BUILTIN_CN_DIRECT_DOMAINS
                } else {
                    BUILTIN_CN_DIRECT_DOMAINS
                }
                rules.add(
                    linkedMapOf(
                        "type" to "field",
                        "domain" to directDomains.distinct(),
                        "outboundTag" to "direct"
                    )
                )

                // 5. Bypass CN & private IPs when geoip.dat is installed
                if (hasGeoAssets) {
                    rules.add(
                        linkedMapOf(
                            "type" to "field",
                            "ip" to listOf("geoip:private", "geoip:cn"),
                            "outboundTag" to "direct"
                        )
                    )
                }
            }
        }

        return linkedMapOf(
            "domainStrategy" to if (routingMode == RoutingMode.RULE && hasGeoAssets) "IPIfNonMatch" else "AsIs",
            "rules" to rules
        )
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
