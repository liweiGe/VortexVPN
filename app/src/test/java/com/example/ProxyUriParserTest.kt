package com.example

import com.example.data.local.ProxyNodeEntity
import com.example.data.model.ProxyProtocol
import com.example.data.model.VpnSettings
import com.example.data.network.ProxyUriParser
import com.example.data.network.SubscriptionFetcher
import com.example.vpn.XrayConfigBuilder
import org.junit.Assert.assertEquals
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
    fun parsesClashYamlVlessVisionAndTrojanWithSkipCertVerify() {
        val yaml = """
            port: 7890
            proxies:
              - { name: '🇭🇰香港 01 | 高级专线', type: vless, server: hk.example.org, port: 443, uuid: 1234-5678-90ab, udp: true, flow: xtls-rprx-vision, tls: true, skip-cert-verify: true, servername: baidu.com }
              - { name: '🇯🇵日本 01', type: trojan, server: jp.example.org, port: 443, password: secret-trojan-pass, udp: true, sni: 0.0.0.0, skip-cert-verify: true }
            proxy-groups:
              - name: Proxy
                type: select
        """.trimIndent()

        val result = ProxyUriParser.parseSubscriptionPayload(yaml)
        assertEquals("Clash YAML", result.formatDetected)
        assertEquals(2, result.nodes.size)

        val vless = result.nodes[0]
        assertEquals(ProxyProtocol.VLESS, vless.protocol)
        assertEquals("1234-5678-90ab", vless.credential)
        assertEquals("xtls-rprx-vision", vless.flow)
        assertEquals("tls", vless.security)
        assertEquals("baidu.com", vless.sni)
        assertTrue(vless.allowInsecure)
        assertEquals("HK", vless.countryCode)

        val vlessEntity = ProxyNodeEntity(
            name = vless.name,
            protocol = vless.protocol.label,
            server = vless.server,
            port = vless.port,
            rawUri = vless.rawUri,
            credential = vless.credential,
            method = vless.method,
            flow = vless.flow,
            security = vless.security,
            transport = vless.transport,
            sni = vless.sni,
            allowInsecure = vless.allowInsecure
        )
        val sampleSha = "60cb5199c9a7c215abcdef0123456789abcdef0123456789abcdef0123456789"
        val tunJson = XrayConfigBuilder.buildTunConfig(
            node = vlessEntity,
            settings = VpnSettings(),
            resolvedServerIp = "203.0.113.10",
            pinnedPeerCertSha256 = sampleSha
        )
        assertTrue(tunJson.contains("\"protocol\":\"tun\""))
        assertTrue(tunJson.contains("\"protocol\":\"vless\""))
        assertTrue(tunJson.contains("\"address\":\"203.0.113.10\""))
        assertTrue(tunJson.contains("\"id\":\"1234-5678-90ab\""))
        assertTrue(tunJson.contains("\"flow\":\"xtls-rprx-vision\""))
        assertTrue(tunJson.contains("\"pinnedPeerCertSha256\":\"$sampleSha\""))
        assertTrue(tunJson.contains("\"serverName\":\"baidu.com\""))
        assertTrue(!tunJson.contains("\"allowInsecure\""))
        assertTrue(!tunJson.contains("\"vnext\""))

        val trojan = result.nodes[1]
        assertEquals(ProxyProtocol.TROJAN, trojan.protocol)
        assertEquals("secret-trojan-pass", trojan.credential)
        assertTrue(trojan.allowInsecure)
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
