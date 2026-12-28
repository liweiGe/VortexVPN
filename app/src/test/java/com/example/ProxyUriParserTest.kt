package com.example

import com.example.data.local.ProxyNodeEntity
import com.example.data.model.ProxyProtocol
import com.example.data.model.RoutingMode
import com.example.data.model.VpnSettings
import com.example.data.network.ProxyUriParser
import com.example.data.network.SubscriptionFetcher
import com.example.vpn.XrayConfigBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class ProxyUriParserTest {

    @Test
    fun parsesBase64SubscriptionWithMultipleProtocols() {
        val vmessJson = """{"v":"2","ps":"🇭🇰 香港 IPLC 01","add":"hk1.example.net","port":"443","id":"11111111-2222-3333-4444-555555555555","aid":"0","net":"ws","type":"none","host":"cdn.example.net","path":"/ws","tls":"tls"}"""
        val vmessUri = "vmess://" + Base64.getEncoder().encodeToString(vmessJson.toByteArray())
        val vlessUri = "vless://aaaa-bbbb@jp.example.net:443?security=reality&sni=www.microsoft.com&type=grpc&flow=xtls-rprx-vision&pbk=PUBKEY123&sid=abcd#日本东京01"
        val trojanUri = "trojan://secretpass@sg.example.net:8443?sni=sg.example.net&allowInsecure=1#Singapore%20Fast"
        val ssUserInfo = Base64.getEncoder().encodeToString("aes-256-gcm:mypassword".toByteArray())
        val ssUri = "ss://$ssUserInfo@us.example.net:9000#US-West-01"
        val hy2Uri = "hy2://token123@de.example.net:443?sni=de.example.net&insecure=1#德国法兰克福"

        val plainBody = listOf(vmessUri, vlessUri, trojanUri, ssUri, hy2Uri).joinToString("\n")
        val base64Body = Base64.getEncoder().encodeToString(plainBody.toByteArray())

        val result = ProxyUriParser.parseSubscriptionPayload(base64Body)
        assertEquals("Base64 URI", result.formatDetected)
        assertEquals(5, result.nodes.size)

        assertEquals(ProxyProtocol.VMESS, result.nodes[0].protocol)
        assertEquals("11111111-2222-3333-4444-555555555555", result.nodes[0].credential)
        assertEquals("hk1.example.net", result.nodes[0].server)
        assertEquals(443, result.nodes[0].port)
        assertEquals("HK", result.nodes[0].countryCode)

        assertEquals(ProxyProtocol.VLESS, result.nodes[1].protocol)
        assertEquals("aaaa-bbbb", result.nodes[1].credential)
        assertEquals("xtls-rprx-vision", result.nodes[1].flow)
        assertEquals("PUBKEY123", result.nodes[1].publicKey)
        assertEquals("JP", result.nodes[1].countryCode)
        assertEquals("reality", result.nodes[1].security)

        assertEquals(ProxyProtocol.TROJAN, result.nodes[2].protocol)
        assertEquals("secretpass", result.nodes[2].credential)
        assertTrue(result.nodes[2].allowInsecure)
        assertEquals("Singapore Fast", result.nodes[2].name)

        assertEquals(ProxyProtocol.SHADOWSOCKS, result.nodes[3].protocol)
        assertEquals("aes-256-gcm", result.nodes[3].method)
        assertEquals("mypassword", result.nodes[3].credential)

        assertEquals(ProxyProtocol.HYSTERIA2, result.nodes[4].protocol)
        assertEquals("token123", result.nodes[4].credential)
        assertTrue(result.nodes[4].allowInsecure)
    }

    @Test
    fun parsesComplexClashYamlWithAnchorsNestedWsOptsAndRealityOpts() {
        val yaml = """
            port: 7890
            x-base-vless: &base_vless
              type: vless
              udp: true
              tls: true
              client-fingerprint: chrome
            proxies:
              - <<: *base_vless
                name: "🇺🇸 美国 Reality 01"
                server: us-reality.example.org
                port: 443
                uuid: 1111-2222-3333
                flow: xtls-rprx-vision
                servername: www.microsoft.com
                reality-opts:
                  public-key: REALITY_PUB_KEY_XYZ
                  short-id: 99aabb
              - name: "🇸🇬 新加坡 WS 02"
                type: vmess
                server: sg-ws.example.org
                port: 443
                uuid: 4444-5555-6666
                cipher: auto
                tls: true
                network: ws
                ws-opts:
                  path: /ray-ws
                  headers:
                    Host: cdn.sg-ws.example.org
                alpn:
                  - h2
                  - http/1.1
        """.trimIndent()

        val result = ProxyUriParser.parseSubscriptionPayload(yaml)
        assertEquals("Clash YAML", result.formatDetected)
        assertEquals(2, result.nodes.size)

        val reality = result.nodes[0]
        assertEquals(ProxyProtocol.VLESS, reality.protocol)
        assertEquals("reality", reality.security)
        assertEquals("REALITY_PUB_KEY_XYZ", reality.publicKey)
        assertEquals("99aabb", reality.shortId)
        assertEquals("chrome", reality.fingerprint)
        assertEquals("US", reality.countryCode)

        val wsNode = result.nodes[1]
        assertEquals(ProxyProtocol.VMESS, wsNode.protocol)
        assertEquals("ws", wsNode.transport)
        assertEquals("/ray-ws", wsNode.path)
        assertEquals("cdn.sg-ws.example.org", wsNode.host)
        assertEquals("h2,http/1.1", wsNode.alpn)
        assertEquals("SG", wsNode.countryCode)
    }

    @Test
    fun buildsSmartSplitConfigWithAndWithoutGeoAssets() {
        val sampleNode = ProxyNodeEntity(
            name = "🇭🇰香港 01",
            protocol = ProxyProtocol.VLESS.label,
            server = "hk.example.org",
            port = 443,
            rawUri = "vless://1234@hk.example.org:443",
            credential = "1234-5678-90ab",
            method = "none",
            flow = "xtls-rprx-vision",
            security = "tls",
            transport = "tcp",
            sni = "baidu.com",
            allowInsecure = true
        )
        val sampleSha = "60cb5199c9a7c215abcdef0123456789abcdef0123456789abcdef0123456789"
        val ruleSettings = VpnSettings(routingMode = RoutingMode.RULE, dnsServer = "1.1.1.1", domesticDnsServer = "223.5.5.5")

        val builtinRuleJson = XrayConfigBuilder.buildTunConfig(
            node = sampleNode,
            settings = ruleSettings,
            resolvedServerIp = "203.0.113.10",
            pinnedPeerCertSha256 = sampleSha,
            hasGeoAssets = false
        )
        assertTrue(builtinRuleJson.contains("\"protocol\":\"tun\""))
        assertTrue(builtinRuleJson.contains("\"protocol\":\"dns\""))
        assertTrue(builtinRuleJson.contains("\"outboundTag\":\"dns-out\""))
        assertTrue(builtinRuleJson.contains("\"100.64.0.0/10\""))
        assertTrue(builtinRuleJson.contains("\"domain:google.com\""))
        assertTrue(builtinRuleJson.contains("\"domain:qq.com\""))
        assertTrue(builtinRuleJson.contains("\"223.5.5.5\""))
        assertTrue(builtinRuleJson.contains("\"address\":\"203.0.113.10\""))
        assertTrue(builtinRuleJson.contains("\"pinnedPeerCertSha256\":\"$sampleSha\""))
        assertFalse(builtinRuleJson.contains("\"geosite:cn\""))
        assertFalse(builtinRuleJson.contains("\"allowInsecure\""))
        assertFalse(builtinRuleJson.contains("\"vnext\""))

        val fullGeoJson = XrayConfigBuilder.buildTunConfig(
            node = sampleNode,
            settings = ruleSettings,
            resolvedServerIp = "203.0.113.10",
            pinnedPeerCertSha256 = sampleSha,
            hasGeoAssets = true
        )
        assertTrue(fullGeoJson.contains("\"domainStrategy\":\"IPIfNonMatch\""))
        assertTrue(fullGeoJson.contains("\"geosite:google\""))
        assertTrue(fullGeoJson.contains("\"geosite:cn\""))
        assertTrue(fullGeoJson.contains("\"geoip:cn\""))
    }

    @Test
    fun publicNonLanRoutesExcludePrivateAndCgnatWhileCoveringPublicIps() {
        fun ipToInt(ip: String): Long {
            val p = ip.split(".").map { it.toLong() }
            return (p[0] shl 24) or (p[1] shl 16) or (p[2] shl 8) or p[3]
        }

        fun isRoutedThroughVpn(ip: String): Boolean {
            val target = ipToInt(ip)
            return XrayConfigBuilder.PUBLIC_NON_LAN_IPV4_ROUTES.any { (net, prefix) ->
                val mask = if (prefix == 0) 0L else (0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL
                (target and mask) == (ipToInt(net) and mask)
            }
        }

        // Private, loopback, link-local, carrier CGNAT, and multicast MUST bypass TUN
        listOf(
            "0.0.0.1",
            "10.0.0.1",
            "100.64.0.1",
            "100.127.255.254",
            "127.0.0.1",
            "169.254.1.1",
            "172.16.0.1",
            "172.31.255.254",
            "192.168.1.1",
            "224.0.0.1"
        ).forEach { excludedIp ->
            assertFalse("Expected $excludedIp to bypass TUN", isRoutedThroughVpn(excludedIp))
        }

        // Public IPs (including boundaries right outside CGNAT & RFC1918) MUST route through TUN
        listOf(
            "1.1.1.1",
            "8.8.8.8",
            "100.63.255.254",
            "100.128.0.1",
            "142.250.190.46",
            "172.15.255.254",
            "172.32.0.1",
            "192.167.255.254",
            "192.169.0.1",
            "223.5.5.5"
        ).forEach { publicIp ->
            assertTrue("Expected $publicIp to route via TUN", isRoutedThroughVpn(publicIp))
        }
    }

    @Test
    fun skipsUnsupportedClashProtocolsAndReportsCount() {
        val yaml = """
            proxies:
              - name: "🇭🇰 香港: IPLC 01"
                type: trojan
                server: hk.example.org
                port: 443
                password: secret
              - name: "Old SSR"
                type: ssr
                server: ssr.example.org
                port: 8388
                password: pass
                cipher: aes-256-cfb
              - name: "Snell Node"
                type: snell
                server: snell.example.org
                port: 443
                psk: mypsk
              - name: "TUIC Node"
                type: tuic
                server: tuic.example.org
                port: 443
        """.trimIndent()

        val result = ProxyUriParser.parseSubscriptionPayload(yaml)
        assertEquals("Clash YAML", result.formatDetected)
        assertEquals(1, result.nodes.size)
        assertEquals(3, result.skippedUnsupportedCount)
        assertEquals("🇭🇰 香港: IPLC 01", result.nodes[0].name)

        // Malformed YAML should fail safely without throwing
        val malformed = ProxyUriParser.parseSubscriptionPayload("proxies:\n  - [unclosed: {broken")
        assertEquals(0, malformed.nodes.size)
    }

    @Test
    fun parsesSubscriptionUserInfoHeader() {
        val fetcher = SubscriptionFetcher()
        val info = fetcher.parseUserInfoHeader("upload=1073741824; download=5368709120; total=107374182400; expire=1893456000")
        assertEquals(1073741824L, info.uploadBytes)
        assertEquals(5368709120L, info.downloadBytes)
        assertEquals(107374182400L, info.totalBytes)
        assertEquals(1893456000L, info.expireTimestampSec)
        assertTrue(info.totalBytes > info.downloadBytes)
    }
}
