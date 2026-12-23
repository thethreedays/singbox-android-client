package io.github.thethreedays.singboxclient.subscription

import java.util.Base64

/**
 * 分享链接解析。一行一个节点，扫完即丢弃原文，所以额外空间是 O(节点) 而不是 O(节点 + 原文副本)。
 * 坏行跳过，不让一行格式错误毁掉整份订阅。
 */
internal object ShareLinkParser {
    fun parseLines(text: String, factory: NodeFactory = NodeFactory()): ParseResult {
        val nodes = LinkedHashMap<String, ProxyNode>()
        var skipped = 0
        val reasons = LinkedHashSet<String>()
        for (line in text.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("//")) continue
            if (rejectedShareTransport(trimmed)) {
                skipped += 1
                reasons += Transports.XHTTP_REASON
                continue
            }
            val node = parse(trimmed, factory)
            if (node == null) {
                skipped += 1
            } else {
                // putIfAbsent：同一份订阅里的重复节点只留第一次出现的名字和顺序。均摊 O(1)。
                nodes.putIfAbsent(node.id, node)
            }
        }
        return ParseResult(nodes.values.toList(), skipped, reasons.toList())
    }

    fun parse(line: String, factory: NodeFactory): ProxyNode? {
        val scheme = line.substringBefore("://", "").lowercase()
        if (scheme.isEmpty()) return null
        return try {
            when (scheme) {
                "vless" -> parseStandard(line, factory, Protocols.VLESS, secretIsUuid = true)
                "trojan" -> parseStandard(line, factory, Protocols.TROJAN, secretIsUuid = false)
                "hysteria2", "hy2" -> parseStandard(line, factory, Protocols.HYSTERIA2, secretIsUuid = false)
                "tuic" -> parseTuic(line, factory)
                "vmess" -> parseVmess(line, factory)
                "ss" -> parseShadowsocks(line, factory)
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseStandard(
        line: String,
        factory: NodeFactory,
        protocol: String,
        secretIsUuid: Boolean,
    ): ProxyNode? {
        val parts = splitUrl(line) ?: return null
        val secret = urlDecode(parts.userInfo)
        if (secretIsUuid && secret.isBlank()) return null
        val query = parts.query
        val security = query["security"].orEmpty()
        if (security.equals("reality", true) && query["pbk"].isNullOrBlank()) return null
        val tls = security.equals("tls", true) ||
            security.equals("reality", true) ||
            !query["sni"].isNullOrBlank() ||
            protocol == Protocols.HYSTERIA2 ||
            protocol == Protocols.TROJAN
        val network = (query["type"] ?: query["network"])?.trim()?.lowercase()?.ifBlank { null }
        val rawPath = Transports.pathOf(query)
        val (cleanPath, maxEarlyData, earlyDataHeader) = if (network == "ws") {
            splitWsEarlyData(rawPath)
        } else {
            Triple(rawPath, null, null)
        }
        var host = query["host"]?.trim()?.ifBlank { null }
        var sni = (query["sni"] ?: query["peer"])?.trim()?.ifBlank { null }
        if (network == "ws" || network == "httpupgrade") {
            if (sni == null) sni = host
            if (host == null) host = sni
        }
        val (echEnabled, echQueryServerName) = parseEchParam(query["ech"])
        return factory.create(
            name = parts.name,
            protocol = protocol,
            server = parts.host,
            port = parts.port,
            secret = secret,
            network = network,
            path = cleanPath,
            host = host,
            sni = sni,
            alpn = query["alpn"],
            flow = query["flow"],
            tls = tls,
            insecureRequested = flag(query["insecure"] ?: query["allowInsecure"]),
            realityPublicKey = query["pbk"],
            realityShortId = query["sid"],
            clientFingerprint = query["fp"],
            hopPorts = query["mport"] ?: query["hop"],
            obfs = query["obfs"],
            obfsPassword = query["obfs-password"] ?: query["obfs_password"],
            maxEarlyData = maxEarlyData,
            earlyDataHeaderName = earlyDataHeader,
            echEnabled = echEnabled,
            echQueryServerName = echQueryServerName,
            tlsFragment = flag(query["fragment"] ?: query["frag"]),
        )
    }

    private fun parseTuic(line: String, factory: NodeFactory): ProxyNode? {
        val parts = splitUrl(line) ?: return null
        val user = urlDecode(parts.userInfo)
        val uuid = user.substringBefore(':')
        val password = user.substringAfter(':', "")
        if (uuid.isBlank() || password.isBlank()) return null
        val query = parts.query
        return factory.create(
            name = parts.name,
            protocol = Protocols.TUIC,
            server = parts.host,
            port = parts.port,
            secret = "$uuid:$password",
            sni = query["sni"],
            alpn = query["alpn"],
            congestion = query["congestion_control"],
            tls = true,
            insecureRequested = flag(query["insecure"] ?: query["allow_insecure"]),
        )
    }

    private fun parseVmess(line: String, factory: NodeFactory): ProxyNode? {
        val after = line.substringAfter("://")
        val payload = after.substringBefore('#')
        val fragName = urlDecode(after.substringAfter('#', ""))
        val json = decodeBase64Flexible(payload).toString(Charsets.UTF_8)
        val element = kotlinx.serialization.json.Json.parseToJsonElement(json)
        val obj = element as? kotlinx.serialization.json.JsonObject ?: return null
        fun field(key: String): String {
            val primitive = obj[key] as? kotlinx.serialization.json.JsonPrimitive ?: return ""
            return primitive.content
        }
        val port = field("port").toIntOrNull() ?: return null
        val tls = field("tls").equals("tls", true) || field("tls").equals("reality", true)
        val network = field("net").ifBlank { "tcp" }.trim().lowercase()
        val rawPath = field("path").ifBlank { field("serviceName") }.ifBlank { field("service-name") }.ifBlank { null }
        val (cleanPath, maxEarlyData, earlyDataHeader) = if (network == "ws") {
            splitWsEarlyData(rawPath)
        } else {
            Triple(rawPath, null, null)
        }
        var host = field("host").ifBlank { null }
        var sni = field("sni").ifBlank { null }
        if (network == "ws" || network == "httpupgrade") {
            if (sni == null) sni = host
            if (host == null) host = sni
        }
        val (echEnabled, echQueryServerName) = parseEchParam(field("ech").ifBlank { null })
        return factory.create(
            name = field("ps").ifBlank { fragName },
            protocol = Protocols.VMESS,
            server = field("add"),
            port = port,
            secret = field("id"),
            method = field("scy").ifBlank { "auto" },
            network = network,
            path = cleanPath,
            host = host,
            sni = sni,
            alpn = field("alpn").ifBlank { null },
            tls = tls,
            realityPublicKey = field("pbk").ifBlank { null },
            realityShortId = field("sid").ifBlank { null },
            clientFingerprint = field("fp").ifBlank { null },
            alterId = field("aid").toIntOrNull() ?: 0,
            maxEarlyData = maxEarlyData,
            earlyDataHeaderName = earlyDataHeader,
            echEnabled = echEnabled,
            echQueryServerName = echQueryServerName,
        )
    }

    private fun parseShadowsocks(line: String, factory: NodeFactory): ProxyNode? {
        val body = line.substringAfter("://")
        val named = body.substringBefore('#')
        val name = urlDecode(body.substringAfter('#', ""))
        return if ('@' in named) {
            parseSip002(named, name, factory)
        } else {
            parseLegacyShadowsocks(named, name, factory)
        }
    }

    private fun parseSip002(named: String, name: String, factory: NodeFactory): ProxyNode? {
        val userHost = named.substringBefore('?')
        val userInfo = userHost.substringBeforeLast('@')
        val hostPort = userHost.substringAfterLast('@')
        val (host, port) = splitHostPort(hostPort) ?: return null
        val decodedUser = decodeUserInfo(userInfo)
        val method = decodedUser.substringBefore(':')
        val password = decodedUser.substringAfter(':', "")
        if (method.isBlank() || password.isBlank()) return null
        return factory.create(
            name = name,
            protocol = Protocols.SHADOWSOCKS,
            server = host,
            port = port,
            secret = password,
            method = method,
        )
    }

    private fun parseLegacyShadowsocks(payload: String, name: String, factory: NodeFactory): ProxyNode? {
        val decoded = decodeBase64Flexible(payload.substringBefore('?')).toString(Charsets.UTF_8)
        val method = decoded.substringBefore(':')
        val rest = decoded.substringAfter(':')
        val password = rest.substringBeforeLast('@')
        val hostPort = rest.substringAfterLast('@')
        val (host, port) = splitHostPort(hostPort) ?: return null
        return factory.create(
            name = name,
            protocol = Protocols.SHADOWSOCKS,
            server = host,
            port = port,
            secret = password,
            method = method,
        )
    }

    private fun rejectedShareTransport(line: String): Boolean {
        val scheme = line.substringBefore("://", "").lowercase()
        if (scheme == "vmess") {
            val json = runCatching { decodeBase64Flexible(line.substringAfter("://")).toString(Charsets.UTF_8) }.getOrNull()
                ?: return false
            val net = Regex(""""net"\s*:\s*"([^"]+)"""").find(json)?.groupValues?.get(1)
            return Transports.rejected(net)
        }
        val query = parseQuery(line.substringAfter("://").substringBefore('#').substringAfter('?', ""))
        return Transports.rejected(query["type"] ?: query["network"])
    }

    private fun decodeUserInfo(userInfo: String): String {
        // 标准 base64 不含冒号。有冒号就是已经解码的 method:password。
        if (':' in userInfo) return urlDecode(userInfo)
        return runCatching { decodeBase64Flexible(userInfo).toString(Charsets.UTF_8) }
            .getOrElse { urlDecode(userInfo) }
    }
}

internal data class SplitUrl(
    val userInfo: String,
    val host: String,
    val port: Int,
    val query: Map<String, String>,
    val name: String,
)

internal fun splitUrl(line: String): SplitUrl? {
    val withoutScheme = line.substringAfter("://")
    val name = urlDecode(withoutScheme.substringAfter('#', ""))
    val beforeName = withoutScheme.substringBefore('#')
    val query = parseQuery(beforeName.substringAfter('?', ""))
    val beforeQuery = beforeName.substringBefore('?')
    val userInfo = beforeQuery.substringBeforeLast('@')
    val hostPort = beforeQuery.substringAfterLast('@')
    if (userInfo == hostPort) return null
    val (host, port) = splitHostPort(hostPort) ?: return null
    return SplitUrl(userInfo, host, port, query, name)
}

internal fun splitHostPort(hostPort: String): Pair<String, Int>? {
    val host: String
    val portText: String
    if (hostPort.startsWith("[")) {
        val end = hostPort.indexOf(']')
        if (end < 0) return null
        host = hostPort.substring(1, end)
        portText = hostPort.substring(end + 1).removePrefix(":")
    } else {
        host = hostPort.substringBeforeLast(':')
        portText = hostPort.substringAfterLast(':')
    }
    val port = portText.toIntOrNull() ?: return null
    if (host.isBlank()) return null
    return host to port
}

internal fun parseQuery(query: String): Map<String, String> {
    if (query.isBlank()) return emptyMap()
    val map = LinkedHashMap<String, String>()
    for (pair in query.split('&')) {
        if (pair.isEmpty()) continue
        val key = urlDecode(pair.substringBefore('='))
        val value = urlDecode(pair.substringAfter('=', ""))
        map[key] = value
    }
    return map
}

internal fun urlDecode(value: String): String {
    if ('%' !in value) return value
    val bytes = ArrayList<Byte>(value.length)
    var i = 0
    while (i < value.length) {
        val ch = value[i]
        if (ch == '%' && i + 2 < value.length) {
            val hi = value[i + 1].digitToIntOrNull(16)
            val lo = value[i + 2].digitToIntOrNull(16)
            if (hi != null && lo != null) {
                bytes.add(((hi shl 4) or lo).toByte())
                i += 3
                continue
            }
        }
        val encoded = ch.toString().toByteArray(Charsets.UTF_8)
        for (b in encoded) bytes.add(b)
        i += 1
    }
    return bytes.toByteArray().toString(Charsets.UTF_8)
}

internal fun splitWsEarlyData(rawPath: String?): Triple<String?, Int?, String?> {
    if (rawPath.isNullOrBlank()) return Triple(rawPath, null, null)
    val qIdx = rawPath.indexOf('?')
    if (qIdx < 0) return Triple(rawPath, null, null)
    val base = rawPath.substring(0, qIdx)
    val query = rawPath.substring(qIdx + 1)
    val kept = ArrayList<String>()
    var ed: Int? = null
    for (pair in query.split('&')) {
        if (pair.isEmpty()) continue
        val key = pair.substringBefore('=')
        val value = pair.substringAfter('=', "")
        if (key.equals("ed", true)) {
            val parsed = value.toIntOrNull()
            if (parsed != null && parsed > 0) {
                ed = parsed.coerceIn(1, 4096)
                continue
            }
        }
        kept.add(pair)
    }
    if (ed == null) return Triple(rawPath, null, null)
    val clean = if (kept.isEmpty()) base.ifEmpty { "/" } else "$base?${kept.joinToString("&")}"
    return Triple(clean, ed, "Sec-WebSocket-Protocol")
}

internal fun parseEchParam(raw: String?): Pair<Boolean, String?> {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty()) return false to null
    val lower = trimmed.lowercase()
    if (lower == "0" || lower == "false" || lower == "off") return false to null
    if (lower == "1" || lower == "true") return true to null
    val qsn = trimmed.substringBefore('+').trim().ifBlank { null }
    return true to qsn
}

internal fun flag(value: String?): Boolean =
    value == "1" || value.equals("true", true)

internal fun decodeBase64Flexible(raw: String): ByteArray {
    val cleaned = raw.trim().replace("\n", "").replace("\r", "")
    val padded = when (cleaned.length % 4) {
        2 -> "$cleaned=="
        3 -> "$cleaned="
        else -> cleaned
    }
    return try {
        Base64.getDecoder().decode(padded)
    } catch (_: IllegalArgumentException) {
        Base64.getUrlDecoder().decode(padded)
    }
}
