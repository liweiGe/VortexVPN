package com.example.data.network

import com.example.data.model.ParsedProxyNode
import com.example.data.model.ProxyProtocol
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * Parses VPN subscription payloads across Base64 URI lists, plain-text URI lists,
 * and Clash / Clash.Meta YAML configurations while preserving full protocol credentials,
 * XTLS flow, TLS/Reality settings, and transport options.
 */
object ProxyUriParser {

    data class ParseOutput(
        val nodes: List<ParsedProxyNode>,
        val formatDetected: String
    )

    private val uriSchemeRegex = Regex(
        "^(vmess|vless|trojan|ss|hy2|hysteria2|socks5|socks|http|https)://",
        RegexOption.IGNORE_CASE
    )

    fun parseSubscriptionPayload(rawBody: String): ParseOutput {
        val trimmed = rawBody.trim().removePrefix("\uFEFF")
        if (trimmed.isEmpty()) {
            return ParseOutput(emptyList(), "EMPTY")
        }

        // 1. Detect Clash / Clash.Meta YAML format
        if (looksLikeClashYaml(trimmed)) {
            val yamlNodes = parseClashYaml(trimmed)
            if (yamlNodes.isNotEmpty()) {
                return ParseOutput(yamlNodes, "Clash YAML")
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
                val yamlNodes = parseClashYaml(decoded)
                if (yamlNodes.isNotEmpty()) {
                    return ParseOutput(yamlNodes, "Base64 Clash YAML")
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
        val fields = parseSimpleJsonObject(decodedJson)
        val server = fields["add"]?.trim().orEmpty()
        val port = fields["port"]?.trim()?.toIntOrNull() ?: return null
        if (server.isEmpty() || port !in 1..65535) return null

        val remark = fields["ps"]?.trim().orEmpty().ifEmpty { "$server:$port" }
        val uuid = fields["id"]?.trim().orEmpty()
        val scy = fields["scy"]?.trim().orEmpty().ifEmpty { "auto" }
        val tls = fields["tls"]?.trim().orEmpty()
        val net = fields["net"]?.trim().orEmpty().ifEmpty { "tcp" }
        val sni = fields["sni"]?.trim().orEmpty()
        val host = fields["host"]?.trim().orEmpty()
        val path = fields["path"]?.trim().orEmpty()
        val fp = fields["fp"]?.trim().orEmpty()
        val alpn = fields["alpn"]?.trim().orEmpty()
        val insecure = fields["allowInsecure"]?.equals("true", true) == true ||
            fields["allowInsecure"] == "1" ||
            fields["skip-cert-verify"]?.equals("true", true) == true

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
        val path = queryParams["path"] ?: queryParams["serviceName"] ?: queryParams["servicename"] ?: ""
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

    private fun parseClashYaml(yaml: String): List<ParsedProxyNode> {
        val nodes = mutableListOf<ParsedProxyNode>()
        val lines = yaml.lines()
        var inProxies = false
        var proxiesIndent = -1
        var currentMap = linkedMapOf<String, String>()

        fun flushCurrent() {
            if (currentMap.isNotEmpty()) {
                buildNodeFromYamlMap(currentMap)?.let { nodes.add(it) }
                currentMap = linkedMapOf()
            }
        }

        for (rawLine in lines) {
            val lineWithoutComment = stripYamlComment(rawLine)
            val trimmed = lineWithoutComment.trim()
            if (trimmed.isEmpty()) continue

            val indent = rawLine.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)

            if (!inProxies) {
                if (trimmed == "proxies:" || trimmed.startsWith("proxies:")) {
                    inProxies = true
                    proxiesIndent = indent
                }
                continue
            }

            if (indent <= proxiesIndent && !trimmed.startsWith("-")) {
                flushCurrent()
                inProxies = false
                continue
            }

            if (trimmed.startsWith("- ")) {
                flushCurrent()
                val afterDash = trimmed.removePrefix("- ").trim()
                if (afterDash.startsWith("{") && afterDash.endsWith("}")) {
                    val inlineMap = parseInlineYamlMap(afterDash)
                    buildNodeFromYamlMap(inlineMap)?.let { nodes.add(it) }
                } else {
                    parseKeyValue(afterDash)?.let { (k, v) -> currentMap[k] = v }
                }
            } else {
                parseKeyValue(trimmed)?.let { (k, v) ->
                    if (v.startsWith("{") && v.endsWith("}")) {
                        // Flatten nested inline maps like ws-opts: { path: /ws, headers: { Host: a.com } }
                        parseInlineYamlMap(v).forEach { (nk, nv) ->
                            if (nk !in currentMap) currentMap[nk] = nv
                        }
                    } else if (k !in currentMap) {
                        currentMap[k] = v
                    }
                }
            }
        }
        flushCurrent()
        return nodes
    }

    private fun buildNodeFromYamlMap(map: Map<String, String>): ParsedProxyNode? {
        val server = map["server"]?.trim().orEmpty()
        val port = map["port"]?.trim()?.toIntOrNull() ?: return null
        if (server.isEmpty() || port !in 1..65535) return null

        val typeRaw = map["type"]?.trim().orEmpty()
        val protocol = ProxyProtocol.fromString(typeRaw)
        val name = map["name"]?.trim().orEmpty().ifEmpty { "$server:$port" }
        val network = map["network"]?.trim().orEmpty().ifEmpty { "tcp" }
        val tls = map["tls"]?.trim().orEmpty()
        val cipher = map["cipher"]?.trim().orEmpty()
        val credential = (map["uuid"] ?: map["password"] ?: map["auth"] ?: "").trim()
        val username = map["username"]?.trim().orEmpty()
        val flow = map["flow"]?.trim().orEmpty()
        val sni = (map["servername"] ?: map["sni"] ?: "").trim()
        val host = (map["host"] ?: "").trim()
        val path = (map["path"] ?: map["grpc-service-name"] ?: "").trim()
        val fp = (map["client-fingerprint"] ?: map["fingerprint"] ?: map["fp"] ?: "").trim()
        val pbk = (map["public-key"] ?: map["pbk"] ?: "").trim()
        val sid = (map["short-id"] ?: map["sid"] ?: "").trim()
        val alpn = (map["alpn"] ?: "").trim().removePrefix("[").removeSuffix("]")
        val allowInsecure = map["skip-cert-verify"]?.equals("true", true) == true ||
            map["allow-insecure"]?.equals("true", true) == true ||
            map["insecure"]?.equals("true", true) == true

        val security = when {
            pbk.isNotEmpty() -> "reality"
            tls.equals("true", true) -> "tls"
            protocol == ProxyProtocol.TROJAN || protocol == ProxyProtocol.HYSTERIA2 -> "tls"
            else -> ""
        }

        val method = when (protocol) {
            ProxyProtocol.VLESS -> map["encryption"]?.trim().orEmpty().ifEmpty { "none" }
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

    private fun parseInlineYamlMap(flow: String): Map<String, String> {
        val inner = flow.removePrefix("{").removeSuffix("}")
        val result = linkedMapOf<String, String>()
        val parts = splitRespectingQuotes(inner, ',')
        for (part in parts) {
            val trimmed = part.trim()
            val idx = trimmed.indexOf(':')
            if (idx <= 0) continue
            val key = trimmed.substring(0, idx).trim().lowercase()
            val rawVal = trimmed.substring(idx + 1).trim()
            if (rawVal.startsWith("{") && rawVal.endsWith("}")) {
                // Recursively flatten nested objects (ws-opts, reality-opts, grpc-opts, headers)
                parseInlineYamlMap(rawVal).forEach { (nk, nv) ->
                    if (nk !in result) result[nk] = nv
                }
            } else if (rawVal.startsWith("[") && rawVal.endsWith("]")) {
                result[key] = rawVal.removePrefix("[").removeSuffix("]")
                    .split(",")
                    .joinToString(",") { it.trim().trim('"', '\'') }
            } else {
                val clean = rawVal.trim('"', '\'')
                if (clean.isNotEmpty()) result[key] = clean
            }
        }
        return result
    }

    private fun splitRespectingQuotes(input: String, delimiter: Char): List<String> {
        val out = mutableListOf<String>()
        val current = StringBuilder()
        var inSingle = false
        var inDouble = false
        var braceDepth = 0
        var bracketDepth = 0
        for (ch in input) {
            when {
                ch == '\'' && !inDouble -> {
                    inSingle = !inSingle
                    current.append(ch)
                }
                ch == '"' && !inSingle -> {
                    inDouble = !inDouble
                    current.append(ch)
                }
                !inSingle && !inDouble && ch == '{' -> {
                    braceDepth++
                    current.append(ch)
                }
                !inSingle && !inDouble && ch == '}' -> {
                    braceDepth = (braceDepth - 1).coerceAtLeast(0)
                    current.append(ch)
                }
                !inSingle && !inDouble && ch == '[' -> {
                    bracketDepth++
                    current.append(ch)
                }
                !inSingle && !inDouble && ch == ']' -> {
                    bracketDepth = (bracketDepth - 1).coerceAtLeast(0)
                    current.append(ch)
                }
                !inSingle && !inDouble && braceDepth == 0 && bracketDepth == 0 && ch == delimiter -> {
                    out.add(current.toString())
                    current.clear()
                }
                else -> current.append(ch)
            }
        }
        if (current.isNotEmpty()) out.add(current.toString())
        return out
    }

    private fun parseKeyValue(line: String): Pair<String, String>? {
        val idx = line.indexOf(':')
        if (idx <= 0) return null
        val key = line.substring(0, idx).trim().lowercase()
        val rawVal = line.substring(idx + 1).trim()
        if (rawVal.isEmpty()) return null
        if (rawVal.startsWith("{") && rawVal.endsWith("}")) {
            return key to rawVal
        }
        val value = rawVal.trim('"', '\'')
        if (value.isEmpty()) return null
        return key to value
    }

    private fun stripYamlComment(line: String): String {
        var inSingle = false
        var inDouble = false
        for (i in line.indices) {
            val c = line[i]
            if (c == '\'' && !inDouble) inSingle = !inSingle
            if (c == '"' && !inSingle) inDouble = !inDouble
            if (c == '#' && !inSingle && !inDouble && (i == 0 || line[i - 1].isWhitespace())) {
                return line.substring(0, i)
            }
        }
        return line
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

    private fun parseSimpleJsonObject(json: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        val pairRegex = Regex("\"([^\"]+)\"\\s*:\\s*(?:\"((?:\\\\.|[^\"\\\\])*)\"|(-?\\d+(?:\\.\\d+)?|true|false))")
        for (match in pairRegex.findAll(json)) {
            val key = match.groupValues[1]
            val value = if (match.groupValues[2].isNotEmpty() || match.value.contains(":\"\"")) {
                unescapeJsonString(match.groupValues[2])
            } else {
                match.groupValues[3]
            }
            map[key] = value
        }
        return map
    }

    private fun unescapeJsonString(raw: String): String {
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '\\' && i + 1 < raw.length) {
                when (val next = raw[i + 1]) {
                    '"' -> { sb.append('"'); i += 2 }
                    '\\' -> { sb.append('\\'); i += 2 }
                    '/' -> { sb.append('/'); i += 2 }
                    'n' -> { sb.append('\n'); i += 2 }
                    'r' -> { sb.append('\r'); i += 2 }
                    't' -> { sb.append('\t'); i += 2 }
                    'u' -> {
                        if (i + 5 < raw.length) {
                            val code = raw.substring(i + 2, i + 6).toIntOrNull(16)
                            if (code != null) {
                                sb.append(code.toChar())
                                i += 6
                            } else {
                                sb.append(ch); i++
                            }
                        } else {
                            sb.append(ch); i++
                        }
                    }
                    else -> { sb.append(next); i += 2 }
                }
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString()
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
