package com.example.data.model

enum class ProxyProtocol(val label: String, val schemePrefix: String) {
    VLESS("VLESS", "vless://"),
    VMESS("VMess", "vmess://"),
    TROJAN("Trojan", "trojan://"),
    SHADOWSOCKS("SS", "ss://"),
    HYSTERIA2("HY2", "hy2://"),
    SOCKS5("SOCKS5", "socks5://"),
    HTTP("HTTP", "http://"),
    UNKNOWN("OTHER", "");

    companion object {
        fun fromString(value: String): ProxyProtocol {
            return when (value.trim().uppercase()) {
                "VLESS" -> VLESS
                "VMESS" -> VMESS
                "TROJAN" -> TROJAN
                "SS", "SHADOWSOCKS" -> SHADOWSOCKS
                "HY2", "HYSTERIA2", "HYSTERIA" -> HYSTERIA2
                "SOCKS", "SOCKS5" -> SOCKS5
                "HTTP", "HTTPS" -> HTTP
                else -> UNKNOWN
            }
        }
    }
}

enum class RoutingMode(val title: String, val subtitle: String) {
    RULE("智能分流", "国内直连 · Google/海外走代理"),
    BYPASS_LAN("绕过局域网", "局域网与运营商内网直连"),
    GLOBAL("全局代理", "所有流量通过代理隧道")
}

enum class PerAppProxyMode(val title: String, val subtitle: String) {
    ALL_APPS("全部应用", "所有应用进入隧道并按分流规则路由"),
    ALLOW_LIST("仅代理选中", "仅选中应用走代理（推荐 Google 全家桶防送中）"),
    BYPASS_LIST("绕过选中", "选中国内/银行应用直连，其余应用走代理")
}

enum class VpnStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    DISCONNECTING,
    ERROR
}

data class SpeedSample(
    val timestampMs: Long,
    val downloadBytesPerSec: Long,
    val uploadBytesPerSec: Long
)

data class LogEntry(
    val timestampMs: Long,
    val level: LogLevel,
    val tag: String,
    val message: String
)

enum class LogLevel {
    INFO,
    SUCCESS,
    WARN,
    ERROR
}

data class GeoAssetsStatus(
    val hasGeosite: Boolean = false,
    val hasGeoip: Boolean = false,
    val geositeSizeBytes: Long = 0L,
    val geoipSizeBytes: Long = 0L,
    val lastUpdatedMs: Long = 0L
) {
    val isReady: Boolean get() = hasGeosite && hasGeoip
}

data class InstalledAppInfo(
    val packageName: String,
    val label: String,
    val isGoogleSuite: Boolean = false,
    val isDomesticCommon: Boolean = false
)

data class VpnRuntimeState(
    val status: VpnStatus = VpnStatus.DISCONNECTED,
    val activeNodeId: Long? = null,
    val activeNodeName: String = "",
    val activeNodeServer: String = "",
    val activeNodeProtocol: String = "",
    val coreVersion: String = "",
    val connectedSinceMs: Long = 0L,
    val downloadSpeedBps: Long = 0L,
    val uploadSpeedBps: Long = 0L,
    val totalDownloadBytes: Long = 0L,
    val totalUploadBytes: Long = 0L,
    val handshakeLatencyMs: Int = -1,
    val googleCheckMs: Long = GOOGLE_CHECK_IDLE,
    val isCheckingGoogle: Boolean = false,
    val activeNetworkLabel: String = "",
    val geoRulesActive: Boolean = false,
    val errorMessage: String? = null,
    val speedHistory: List<SpeedSample> = emptyList()
) {
    companion object {
        const val GOOGLE_CHECK_IDLE = -1L
        const val GOOGLE_CHECK_FAILED = -2L
    }
}

data class VpnSettings(
    val selectedNodeId: Long? = null,
    val routingMode: RoutingMode = RoutingMode.RULE,
    val dnsServer: String = "1.1.1.1",
    val domesticDnsServer: String = "223.5.5.5",
    val mtu: Int = 1500,
    val ipv6Enabled: Boolean = false,
    val autoPingOnSync: Boolean = true,
    val perAppMode: PerAppProxyMode = PerAppProxyMode.ALL_APPS,
    val perAppPackages: Set<String> = emptySet(),
    val autoFailoverEnabled: Boolean = true,
    val networkRecoveryEnabled: Boolean = true
)

data class SubscriptionUserInfo(
    val uploadBytes: Long = -1L,
    val downloadBytes: Long = -1L,
    val totalBytes: Long = -1L,
    val expireTimestampSec: Long = -1L
)

data class ParsedProxyNode(
    val name: String,
    val protocol: ProxyProtocol,
    val server: String,
    val port: Int,
    val rawUri: String,
    val credential: String = "",
    val username: String = "",
    val method: String = "",
    val flow: String = "",
    val security: String = "",
    val transport: String = "tcp",
    val sni: String = "",
    val host: String = "",
    val path: String = "",
    val allowInsecure: Boolean = false,
    val fingerprint: String = "",
    val publicKey: String = "",
    val shortId: String = "",
    val alpn: String = "",
    val countryCode: String = "GL"
)

data class FetchedSubscriptionResult(
    val nodes: List<ParsedProxyNode>,
    val userInfo: SubscriptionUserInfo,
    val formatDetected: String,
    val skippedUnsupportedCount: Int = 0
)
