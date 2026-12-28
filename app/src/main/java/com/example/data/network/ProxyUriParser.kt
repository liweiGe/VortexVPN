package com.example.data.network

import com.example.data.model.ParsedProxyNode
import com.example.data.model.ProxyProtocol
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * Parses VPN subscription payloads across Base64 URI lists, plain-text URI lists,
 * and Clash / Clash.Meta / Mihomo YAML configurations using SnakeYAML SafeConstructor
 * (supports multi-line nested ws-opts / grpc-opts / reality-opts / h2-opts, YAML anchors
 * & merge keys, and standard JSON for VMess payloads).
 */
object ProxyUriParser {

    data class ParseOutput(
        val nodes: List<ParsedProxyNode>,
        val formatDetected: String,
        val skippedUnsupportedCount: Int = 0
    )

    private val uriSchemeRegex = Regex(
        "^(vmess|vless|trojan|ss|hy2|hysteria2|socks5|socks|http|https)://",
        RegexOption.IGNORE_CASE
    )

    private fun createSafeYaml(): Yaml {
        val options = LoaderOptions().apply {
            isAllowDuplicateKeys = true
            maxAliasesForCollections = 200
            nestingDepthLimit = 30
            codePointLimit = 10 * 1024 * 1024 // 10 MB subscription limit
        }
        return Yaml(SafeConstructor(options))
    }

    fun parseSubscriptionPayload(rawBody: String): ParseOutput {
        val trimmed = rawBody.trim().removePrefix("\uFEFF")
        if (trimmed.isEmpty()) {
            return ParseOutput(emptyList(), "EMPTY")
        }

        // 1. Detect Clash / Clash.Meta YAML format
        if (looksLikeClashYaml(trimmed)) {
            val (yamlNodes, skipped) = parseClashYaml(trimmed)
            if (yamlNodes.isNotEmpty() || skipped > 0) {
                return ParseOutput(yamlNodes, "Clash YAML", skipped)
            }
        }

        // 2. Check direct plain-text URIs first
        val directUris = parseUriLines(trimmed)
        if (directUris.isNotEmpty()) {
            return ParseOutput(directUris, "URI List")
        }

        // 3. Attempt Base64 decoding (standard for V2Ray / Shadowrocket / SSR subscriptions)
        val decoded = decodeBase64Flexible(trimmed)
        if (!decoded.isNullOrBlank()) {
            if (looksLikeClashYaml(decoded)) {
                val (yamlNodes, skipped) = parseClashYaml(decoded)
                if (yamlNodes.isNotEmpty() || skipped > 0) {
                    return ParseOutput(yamlNodes, "Base64 Clash YAML", skipped)
                }
            }
            val decodedUris = parseUriLines(decoded)
            if (decodedUris.isNotEmpty()) {
                return ParseOutput(decodedUris, "Base64 URI")
            }
        }

        return ParseOutput(emptyList(), "UNKNOWN")
    }

    fun parseUriLines(text: String): List<ParsedProxyNode> {
        return text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && uriSchemeRegex.containsMatchIn(it) }
            .mapNotNull { parseSingleUri(it) }
            .toList()
    }

    fun parseSingleUri(rawUri: String): ParsedProxyNode? {
        val uri = rawUri.trim()
        val lower = uri.lowercase()
        return when {
            lower.startsWith("vmess://") -> parseVmess(uri)
            lower.startsWith("vless://") -> parseStandardUri(uri, ProxyProtocol.VLESS)
            lower.startsWith("trojan://") -> parseStandardUri(uri, ProxyProtocol.TROJAN)
            lower.startsWith("hy2://") || lower.startsWith("hysteria2://") ->
                parseStandardUri(uri, ProxyProtocol.HYSTERIA2)
            lower.startsWith("ss://") -> parseShadowsocks(uri)
            lower.startsWith("socks5://") || lower.startsWith("socks://") ->
                parseStandardUri(uri, ProxyProtocol.SOCKS5)
            lower.startsWith("http://") || lower.startsWith("https://") ->
                parseStandardUri(uri, ProxyProtocol.HTTP)
            else -> null
        }
    }

    private fun parseVmess(rawUri: String): ParsedProxyNode? {
        val payload = rawUri.substringAfter("://").trim()
        if (payload.contains("@") && payload.contains(":")) {
            return parseStandardUri(rawUri, ProxyProtocol.VMESS)
        }
        val decodedJson = decodeBase64Flexible(payload) ?: return null
        val fields = parseJsonObjectViaYaml(decodedJson) ?: return null

        val server = fields.str("add")
        val port = fields.int("port") ?: return null
        if (server.isEmpty() || port !in 1..65535) return null

        val remark = fields.str("ps").ifEmpty { "$server:$port" }
        val uuid = fields.str("id")
        val scy = fields.str("scy").ifEmpty { "auto" }
        val tls = fields.str("tls")
        val net = fields.str("net").ifEmpty { "tcp" }
        val sni = fields.str("sni")
        val host = fields.str("host")
        val path = fields.str("path")
        val fp = fields.str("fp")
        val alpn = fields.str("alpn")
        val insecure = fields.bool("allowinsecure") || fields.bool("skip-cert-verify")

        return ParsedProxyNode(
            name = remark,
            protocol = ProxyProtocol.VMESS,
            server = server,
            port = port,
            rawUri = rawUri,
            credential = uuid,
            method = scy,
            security = if (tls.equals("tls", ignoreCase = true)) "tls" else "",
            transport = net,
            sni = sni.ifEmpty { host },
            host = host,
            path = path,
            allowInsecure = insecure,
            fingerprint = fp,
            alpn = alpn,
            countryCode = detectCountryCode(remark)
        )
    }

    private fun parseStandardUri(rawUri: String, protocol: ProxyProtocol): ParsedProxyNode? {
        val fragment = rawUri.substringAfter("#", "")
            .let { if (it.isNotEmpty()) urlDecodeSafe(it) else "" }
        val withoutFragment = rawUri.substringBefore("#")

        val parsed = runCatching { URI(withoutFragment) }.getOrNull() ?: return null
        val host = parsed.host?.trim()?.removePrefix("[")?.removeSuffix("]").orEmpty()
        val port = when {
            parsed.port in 1..65535 -> parsed.port
            protocol == ProxyProtocol.HTTP && rawUri.startsWith("https://", true) -> 443
            protocol == ProxyProtocol.HTTP -> 80
            protocol == ProxyProtocol.TROJAN || protocol == ProxyProtocol.VLESS ||
                protocol == ProxyProtocol.HYSTERIA2 -> 443
            else -> -1
        }
        if (host.isEmpty() || port !in 1..65535) return null

        val rawUserInfo = parsed.rawUserInfo.orEmpty()
        val decodedUserInfo = if (rawUserInfo.isNotEmpty()) urlDecodeSafe(rawUserInfo) else ""
        var username = ""
        var credential = decodedUserInfo
        if ((protocol == ProxyProtocol.SOCKS5 || protocol == ProxyProtocol.HTTP) && decodedUserInfo.contains(":")) {
            username = decodedUserInfo.substringBefore(":")
            credential = decodedUserInfo.substringAfter(":")
        }

        val queryParams = parseQueryParams(parsed.rawQuery.orEmpty())
        val remark = fragment.trim().ifEmpty { "$host:$port" }
        val security = queryParams["security"]
            ?: if (protocol == ProxyProtocol.TROJAN || protocol == ProxyProtocol.HYSTERIA2) "tls" else ""
        val transport = queryParams["type"] ?: queryParams["net"] ?: "tcp"
        val sni = queryParams["sni"] ?: queryParams["peer"] ?: queryParams["servername"] ?: ""
        val hostHeader = queryParams["host"] ?: ""
        val path = queryParams["path"] ?: queryParams["servicename"] ?: ""
        val flow = queryParams["flow"] ?: ""
        val method = queryParams["encryption"] ?: if (protocol == ProxyProtocol.VLESS) "none" else ""
        val fp = queryParams["fp"] ?: ""
        val pbk = queryParams["pbk"] ?: ""
        val sid = queryParams["sid"] ?: ""
        val alpn = queryParams["alpn"] ?: ""
        val allowInsecure = queryParams["allowinsecure"] in setOf("1", "true") ||
            queryParams["insecure"] in setOf("1", "true") ||
            queryParams["skip-cert-verify"] in setOf("1", "true")

        return ParsedProxyNode(
            name = remark,
            protocol = protocol,
            server = host,
            port = port,
            rawUri = rawUri,
            credential = credential,
            username = username,
            method = method,
            flow = flow,
            security = security,
            transport = transport,
            sni = sni,
            host = hostHeader,
            path = path,
            allowInsecure = allowInsecure,
            fingerprint = fp,
            publicKey = pbk,
            shortId = sid,
            alpn = alpn,
            countryCode = detectCountryCode(remark)
        )
    }

    private fun parseShadowsocks(rawUri: String): ParsedProxyNode? {
        val withoutScheme = rawUri.substringAfter("://")
        val fragment = withoutScheme.substringAfter("#", "")
            .let { if (it.isNotEmpty()) urlDecodeSafe(it) else "" }
        val mainPart = withoutScheme.substringBefore("#").substringBefore("?").trim()

        var method = ""
        var password = ""
        var server = ""
        var port = -1

        if (mainPart.contains("@")) {
            val userInfoRaw = mainPart.substringBefore("@")
            val hostPort = mainPart.substringAfter("@")
            val decodedUserInfo = if (userInfoRaw.contains(":")) {
                urlDecodeSafe(userInfoRaw)
            } else {
                decodeBase64Flexible(userInfoRaw).orEmpty()
            }
            method = decodedUserInfo.substringBefore(":").trim()
            password = decodedUserInfo.substringAfter(":", "").trim()
            val (parsedHost, parsedPort) = splitHostPort(hostPort)
            server = parsedHost
            port = parsedPort
        } else {
            val decoded = decodeBase64Flexible(mainPart) ?: return null
            if (!decoded.contains("@")) return null
            val userInfo = decoded.substringBeforeLast("@")
            val hostPort = decoded.substringAfterLast("@")
            method = userInfo.substringBefore(":").trim()
            password = userInfo.substringAfter(":", "").trim()
            val (parsedHost, parsedPort) = splitHostPort(hostPort)
            server = parsedHost
            port = parsedPort
        }

        if (server.isEmpty() || port !in 1..65535) return null
        val remark = fragment.trim().ifEmpty { "$server:$port" }

        return ParsedProxyNode(
            name = remark,
            protocol = ProxyProtocol.SHADOWSOCKS,
            server = server,
            port = port,
            rawUri = rawUri,
            credential = password,
            method = method.ifEmpty { "chacha20-ietf-poly1305" },
            security = "",
            transport = "tcp",
            countryCode = detectCountryCode(remark)
        )
    }

    private fun looksLikeClashYaml(text: String): Boolean {
        return text.contains("\nproxies:") ||
            text.startsWith("proxies:") ||
            (text.contains("server:") && text.contains("port:") && text.contains("type:"))
    }

    /**
     * Parses Clash / Clash.Meta / Mihomo YAML using SnakeYAML SafeConstructor.
     * Supports YAML anchors/aliases, merge keys (<<:), multi-line nested ws-opts,
     * grpc-opts, reality-opts, h2-opts, http-opts, and inline flow maps.
     */
    private fun parseClashYaml(yamlText: String): Pair<List<ParsedProxyNode>, Int> {
        val loaded = runCatching { createSafeYaml().load<Any?>(yamlText) }.getOrNull()
        val proxyItems: List<Map<String, Any?>> = when (loaded) {
            is Map<*, *> -> {
                val rawProxies = loaded["proxies"] ?: loaded["Proxies"]
                if (rawProxies is List<*>) {
                    rawProxies.mapNotNull { toLowerKeyMap(it) }
                } else {
                    emptyList()
                }
            }
            is List<*> -> loaded.mapNotNull { toLowerKeyMap(it) }
            else -> emptyList()
        }

        val parsed = mutableListOf<ParsedProxyNode>()
        var skippedUnsupported = 0
        for (item in proxyItems) {
            val resolved = resolveYamlMergeKeys(item)
            val protocol = ProxyProtocol.fromString(resolved.str("type"))
            if (protocol == ProxyProtocol.UNKNOWN) {
                skippedUnsupported++
                continue
            }
            val node = buildNodeFromStructuredYamlMap(resolved)
            if (node != null) {
                parsed.add(node)
            } else {
                skippedUnsupported++
            }
        }
        return parsed to skippedUnsupported
    }

    private fun buildNodeFromStructuredYamlMap(map: Map<String, Any?>): ParsedProxyNode? {
        val server = map.str("server")
        val port = map.int("port") ?: return null
        if (server.isEmpty() || port !in 1..65535) return null

        val typeRaw = map.str("type")
        val protocol = ProxyProtocol.fromString(typeRaw)
        if (protocol == ProxyProtocol.UNKNOWN) return null
        val name = map.str("name").ifEmpty { "$server:$port" }
        val network = map.str("network").ifEmpty { "tcp" }
        val tls = map.bool("tls")
        val cipher = map.str("cipher")
        val credential = map.str("uuid").ifEmpty { map.str("password") }.ifEmpty { map.str("auth") }
        val requiresCredential = protocol in setOf(
            ProxyProtocol.VLESS,
            ProxyProtocol.VMESS,
            ProxyProtocol.TROJAN,
            ProxyProtocol.SHADOWSOCKS,
            ProxyProtocol.HYSTERIA2
        )
        if (requiresCredential && credential.isEmpty()) return null
        val username = map.str("username")
        val flow = map.str("flow")

        val wsOpts = toLowerKeyMap(map["ws-opts"])
        val grpcOpts = toLowerKeyMap(map["grpc-opts"])
        val realityOpts = toLowerKeyMap(map["reality-opts"])
        val h2Opts = toLowerKeyMap(map["h2-opts"])
        val httpOpts = toLowerKeyMap(map["http-opts"])
        val wsHeaders = toLowerKeyMap(wsOpts?.get("headers"))
        val httpHeaders = toLowerKeyMap(httpOpts?.get("headers"))

        val sni = map.str("servername").ifEmpty { map.str("sni") }
        val host = wsHeaders?.str("host")?.ifEmpty { "" }
            .orEmpty()
            .ifEmpty { h2Opts?.strFirst("host").orEmpty() }
            .ifEmpty { httpHeaders?.strFirst("host").orEmpty() }
            .ifEmpty { map.str("host") }

        val path = wsOpts?.str("path").orEmpty()
            .ifEmpty { grpcOpts?.str("grpc-service-name").orEmpty() }
            .ifEmpty { h2Opts?.str("path").orEmpty() }
            .ifEmpty { httpOpts?.strFirst("path").orEmpty() }
            .ifEmpty { map.str("path") }
            .ifEmpty { map.str("grpc-service-name") }

        val fp = map.str("client-fingerprint")
            .ifEmpty { map.str("fingerprint") }
            .ifEmpty { map.str("fp") }

        val pbk = realityOpts?.str("public-key").orEmpty()
            .ifEmpty { map.str("public-key") }
            .ifEmpty { map.str("pbk") }

        val sid = realityOpts?.str("short-id").orEmpty()
            .ifEmpty { map.str("short-id") }
            .ifEmpty { map.str("sid") }

        val alpn = extractStringList(map["alpn"]).joinToString(",")
        val allowInsecure = map.bool("skip-cert-verify") ||
            map.bool("allow-insecure") ||
            map.bool("insecure")

        val security = when {
            pbk.isNotEmpty() -> "reality"
            tls -> "tls"
            protocol == ProxyProtocol.TROJAN || protocol == ProxyProtocol.HYSTERIA2 -> "tls"
            else -> ""
        }

        val method = when (protocol) {
            ProxyProtocol.VLESS -> map.str("encryption").ifEmpty { "none" }
            ProxyProtocol.VMESS -> cipher.ifEmpty { "auto" }
            ProxyProtocol.SHADOWSOCKS -> cipher.ifEmpty { "chacha20-ietf-poly1305" }
            else -> cipher
        }

        val synthesizedUri = buildString {
            append(if (protocol.schemePrefix.isNotEmpty()) protocol.schemePrefix else "proxy://")
            if (credential.isNotEmpty()) {
                append(credential)
                append("@")
            }
            append(server)
            append(":")
            append(port)
            val params = mutableListOf<String>()
            if (security.isNotEmpty()) params.add("security=$security")
            if (flow.isNotEmpty()) params.add("flow=$flow")
            if (sni.isNotEmpty()) params.add("sni=$sni")
            if (network != "tcp") params.add("type=$network")
            if (host.isNotEmpty()) params.add("host=$host")
            if (path.isNotEmpty()) params.add("path=$path")
            if (allowInsecure) params.add("allowInsecure=1")
            if (params.isNotEmpty()) {
                append("?")
                append(params.joinToString("&"))
            }
            append("#")
            append(name)
        }

        return ParsedProxyNode(
            name = name,
            protocol = protocol,
            server = server,
            port = port,
            rawUri = synthesizedUri,
            credential = credential,
            username = username,
            method = method,
            flow = flow,
            security = security,
            transport = network,
            sni = sni,
            host = host,
            path = path,
            allowInsecure = allowInsecure,
            fingerprint = fp,
            publicKey = pbk,
            shortId = sid,
            alpn = alpn,
            countryCode = detectCountryCode(name)
        )
    }

    private fun resolveYamlMergeKeys(map: Map<String, Any?>): Map<String, Any?> {
        val mergeVal = map["<<"] ?: return map
        val merged = linkedMapOf<String, Any?>()
        when (mergeVal) {
            is Map<*, *> -> toLowerKeyMap(mergeVal)?.let { merged.putAll(it) }
            is List<*> -> mergeVal.asReversed().forEach { item ->
                toLowerKeyMap(item)?.let { merged.putAll(it) }
            }
        }
        map.forEach { (k, v) ->
            if (k != "<<") merged[k] = v
        }
        return merged
    }

    private fun parseJsonObjectViaYaml(json: String): Map<String, Any?>? {
        val loaded = runCatching { createSafeYaml().load<Any?>(json) }.getOrNull()
        return toLowerKeyMap(loaded)
    }

    private fun toLowerKeyMap(value: Any?): Map<String, Any?>? {
        if (value !is Map<*, *>) return null
        val out = linkedMapOf<String, Any?>()
        value.forEach { (k, v) ->
            if (k != null) {
                out[k.toString().trim().lowercase()] = v
            }
        }
        return out
    }

    private fun Map<String, Any?>.str(key: String): String {
        val v = this[key] ?: return ""
        return when (v) {
            is String -> v.trim()
            is Number, is Boolean -> v.toString()
            else -> ""
        }
    }

    private fun Map<String, Any?>.strFirst(key: String): String {
        val v = this[key] ?: return ""
        return when (v) {
            is String -> v.trim()
            is List<*> -> v.firstOrNull()?.toString()?.trim().orEmpty()
            else -> v.toString().trim()
        }
    }

    private fun Map<String, Any?>.int(key: String): Int? {
        val v = this[key] ?: return null
        return when (v) {
            is Number -> v.toInt()
            is String -> v.trim().toIntOrNull()
            else -> null
        }
    }

    private fun Map<String, Any?>.bool(key: String): Boolean {
        val v = this[key] ?: return false
        return when (v) {
            is Boolean -> v
            is Number -> v.toInt() != 0
            is String -> v.trim().lowercase() in setOf("true", "1", "yes")
            else -> false
        }
    }

    private fun extractStringList(value: Any?): List<String> {
        return when (value) {
            is List<*> -> value.mapNotNull { it?.toString()?.trim()?.takeIf { s -> s.isNotEmpty() } }
            is String -> value.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            else -> emptyList()
        }
    }

    private fun parseQueryParams(rawQuery: String): Map<String, String> {
        if (rawQuery.isEmpty()) return emptyMap()
        return rawQuery.split("&").mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) return@mapNotNull null
            val key = urlDecodeSafe(pair.substring(0, idx)).lowercase()
            val value = urlDecodeSafe(pair.substring(idx + 1))
            key to value
        }.toMap()
    }

    private fun splitHostPort(hostPort: String): Pair<String, Int> {
        val cleaned = hostPort.trim().substringBefore("/")
        return if (cleaned.startsWith("[")) {
            val closing = cleaned.indexOf(']')
            if (closing == -1) return "" to -1
            val host = cleaned.substring(1, closing)
            val port = cleaned.substring(closing + 1).removePrefix(":").toIntOrNull() ?: -1
            host to port
        } else {
            val lastColon = cleaned.lastIndexOf(':')
            if (lastColon <= 0) return "" to -1
            val host = cleaned.substring(0, lastColon).trim()
            val port = cleaned.substring(lastColon + 1).trim().toIntOrNull() ?: -1
            host to port
        }
    }

    private fun urlDecodeSafe(value: String): String {
        return runCatching {
            URLDecoder.decode(value.replace("+", "%2B"), StandardCharsets.UTF_8.name())
        }.getOrDefault(value)
    }

    fun decodeBase64Flexible(input: String): String? {
        val cleaned = input.filter { !it.isWhitespace() }
            .replace('-', '+')
            .replace('_', '/')
        if (cleaned.length < 4) return null

        val padded = when (cleaned.length % 4) {
            0 -> cleaned
            2 -> "$cleaned=="
            3 -> "$cleaned="
            else -> return null
        }

        val out = ByteArray((padded.length / 4) * 3)
        var outIndex = 0
        var i = 0
        while (i < padded.length) {
            val c0 = base64CharValue(padded[i])
            val c1 = base64CharValue(padded[i + 1])
            val c2 = if (padded[i + 2] == '=') -2 else base64CharValue(padded[i + 2])
            val c3 = if (padded[i + 3] == '=') -2 else base64CharValue(padded[i + 3])
            if (c0 < 0 || c1 < 0 || c2 == -1 || c3 == -1) return null

            val b0 = (c0 shl 2) or (c1 shr 4)
            out[outIndex++] = b0.toByte()

            if (c2 != -2) {
                val b1 = ((c1 and 0x0F) shl 4) or (c2 shr 2)
                out[outIndex++] = b1.toByte()
                if (c3 != -2) {
                    val b2 = ((c2 and 0x03) shl 6) or c3
                    out[outIndex++] = b2.toByte()
                }
            }
            i += 4
        }
        return String(out, 0, outIndex, StandardCharsets.UTF_8)
    }

    private fun base64CharValue(ch: Char): Int = when (ch) {
        in 'A'..'Z' -> ch - 'A'
        in 'a'..'z' -> ch - 'a' + 26
        in '0'..'9' -> ch - '0' + 52
        '+' -> 62
        '/' -> 63
        else -> -1
    }

    fun detectCountryCode(remark: String): String {
        val upper = remark.uppercase()
        return when {
            remark.contains("🇭🇰") || remark.contains("香港") || Regex("\\bHK\\b|HONG\\s?KONG").containsMatchIn(upper) -> "HK"
            remark.contains("🇹🇼") || remark.contains("台湾") || remark.contains("台北") || Regex("\\bTW\\b|TAIWAN").containsMatchIn(upper) -> "TW"
            remark.contains("🇯🇵") || remark.contains("日本") || remark.contains("东京") || remark.contains("大阪") || Regex("\\bJP\\b|JAPAN|TOKYO").containsMatchIn(upper) -> "JP"
            remark.contains("🇸🇬") || remark.contains("新加坡") || remark.contains("狮城") || Regex("\\bSG\\b|SINGAPORE").containsMatchIn(upper) -> "SG"
            remark.contains("🇺🇸") || remark.contains("美国") || remark.contains("洛杉矶") || remark.contains("硅谷") || Regex("\\bUS\\b|\\bUSA\\b|UNITED STATES").containsMatchIn(upper) -> "US"
            remark.contains("🇰🇷") || remark.contains("韩国") || remark.contains("首尔") || Regex("\\bKR\\b|KOREA").containsMatchIn(upper) -> "KR"
            remark.contains("🇬🇧") || remark.contains("英国") || remark.contains("伦敦") || Regex("\\bUK\\b|\\bGB\\b|LONDON").containsMatchIn(upper) -> "UK"
            remark.contains("🇩🇪") || remark.contains("德国") || remark.contains("法兰克福") || Regex("\\bDE\\b|GERMANY").containsMatchIn(upper) -> "DE"
            remark.contains("🇫🇷") || remark.contains("法国") || remark.contains("巴黎") || Regex("\\bFR\\b|FRANCE").containsMatchIn(upper) -> "FR"
            remark.contains("🇨🇦") || remark.contains("加拿大") || Regex("\\bCA\\b|CANADA").containsMatchIn(upper) -> "CA"
            remark.contains("🇦🇺") || remark.contains("澳大利亚") || remark.contains("澳洲") || Regex("\\bAU\\b|AUSTRALIA").containsMatchIn(upper) -> "AU"
            remark.contains("🇳🇱") || remark.contains("荷兰") || Regex("\\bNL\\b|NETHERLANDS").containsMatchIn(upper) -> "NL"
            remark.contains("🇮🇳") || remark.contains("印度") || Regex("\\bIN\\b|INDIA").containsMatchIn(upper) -> "IN"
            remark.contains("🇹🇷") || remark.contains("土耳其") || Regex("\\bTR\\b|TURKEY").containsMatchIn(upper) -> "TR"
            else -> "GL"
        }
    }
}
