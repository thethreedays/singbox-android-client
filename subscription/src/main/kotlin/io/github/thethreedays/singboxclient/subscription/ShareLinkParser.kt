package io.github.thethreedays.singboxclient.subscription

import java.net.URLDecoder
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
        val tls = security.equals("tls", true) ||
            security.equals("reality", true) ||
            query.containsKey("sni") ||
            protocol == Protocols.HYSTERIA2 ||
            protocol == Protocols.TROJAN
        return factory.create(
            name = parts.name,
            protocol = protocol,
            server = parts.host,
            port = parts.port,
            secret = secret,
            network = query["type"] ?: query["network"],
            path = Transports.pathOf(query),
            host = query["host"],
            sni = query["sni"] ?: query["peer"],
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
        val payload = line.substringAfter("://")
        val json = decodeBase64Flexible(payload).toString(Charsets.UTF_8)
        val element = kotlinx.serialization.json.Json.parseToJsonElement(json)
        val obj = element as? kotlinx.serialization.json.JsonObject ?: return null
        fun field(key: String): String {
            val primitive = obj[key] as? kotlinx.serialization.json.JsonPrimitive ?: return ""
            return primitive.content
        }
        val port = field("port").toIntOrNull() ?: return null
        val tls = field("tls").equals("tls", true)
        return factory.create(
            name = field("ps"),
            protocol = Protocols.VMESS,
            server = field("add"),
            port = port,
            secret = field("id"),
            method = field("scy").ifBlank { "auto" },
            network = field("net").ifBlank { "tcp" },
            path = field("path").ifBlank { field("serviceName") }.ifBlank { field("service-name") },
            host = field("host"),
            sni = field("sni").ifBlank { field("host") },
            tls = tls,
            alterId = field("aid").toIntOrNull() ?: 0,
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

internal fun urlDecode(value: String): String =
    URLDecoder.decode(value, Charsets.UTF_8.name())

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
