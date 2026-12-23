package io.github.thethreedays.singboxclient.subscription

/**
 * 只扫描 `proxies:` 段，后面的规则、代理组直接停。
 * 时间 O(文件长度)，空间 O(节点数)。不建整棵 YAML 树，是因为机场配置里规则往往比节点大一个数量级，
 * 而我们用不上那些规则（路由由安全默认重写）。
 *
 * 支持块式列表和 `{key: value}` 流式列表。不支持 YAML 锚点；遇到锚点的行会跳过该节点。
 */
internal object ClashYamlParser {
    fun looksLike(text: String): Boolean {
        for (line in text.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.startsWith("proxies:")) return true
            if (trimmed.startsWith("{") || trimmed.contains("://")) return false
        }
        return false
    }

    fun parse(text: String, factory: NodeFactory = NodeFactory()): ParseResult {
        val nodes = LinkedHashMap<String, ProxyNode>()
        var skipped = 0
        val reasons = LinkedHashSet<String>()
        var inProxies = false
        var current: MutableMap<String, String>? = null
        var section = ""

        fun flush() {
            val map = current ?: return
            current = null
            section = ""
            if (Transports.rejected(map["network"])) {
                skipped += 1
                reasons += Transports.XHTTP_REASON
                return
            }
            val node = mapToNode(map, factory)
            if (node == null) {
                if (map["type"] != null) skipped += 1
            } else {
                nodes.putIfAbsent(node.id, node)
            }
        }

        for (raw in text.lineSequence()) {
            val line = raw.trimEnd()
            val trimmed = line.trim()
            if (!inProxies) {
                if (trimmed == "proxies:" || trimmed.startsWith("proxies:")) inProxies = true
                continue
            }
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
            val indent = line.indexOfFirst { !it.isWhitespace() }
            if (indent == 0 && !trimmed.startsWith("-")) {
                flush()
                break
            }
            if (trimmed.startsWith("- ")) {
                flush()
                val rest = trimmed.removePrefix("- ").trim()
                if (rest.startsWith("&") || rest.startsWith("*")) {
                    skipped += 1
                    current = null
                    continue
                }
                current = LinkedHashMap()
                if (rest.startsWith("{") && rest.endsWith("}")) {
                    current?.putAll(parseFlowMap(rest))
                    flush()
                } else {
                    putKey(current, rest, "")
                }
            } else {
                val key = trimmed.substringBefore(':').trim()
                val rawVal = trimmed.substringAfter(':', "").trim()
                if (rawVal.isEmpty() && key in setOf("ws-opts", "grpc-opts", "reality-opts", "headers", "h2-opts")) {
                    section = key
                } else {
                    putKey(current, trimmed, section)
                }
            }
        }
        flush()
        return ParseResult(nodes.values.toList(), skipped, reasons.toList())
    }

    private fun putKey(target: MutableMap<String, String>?, text: String, section: String) {
        if (target == null || !text.contains(':')) return
        val key = text.substringBefore(':').trim()
        val rawValue = text.substringAfter(':').trim()
        if (rawValue.startsWith("&") || rawValue.startsWith("*")) return
        val value = unquote(rawValue)
        if (key.isEmpty() || value == "|" || value == ">") return
        val normalized = if (key == "alpn" && value.startsWith("[") && value.endsWith("]")) {
            value.removePrefix("[").removeSuffix("]")
                .split(',')
                .joinToString(",") { unquote(it) }
        } else {
            value
        }
        target[key] = normalized
        if (section.isNotEmpty()) target["$section.$key"] = normalized
    }

    private fun mapToNode(map: Map<String, String>, factory: NodeFactory): ProxyNode? {
        val type = when (map["type"]?.lowercase()) {
            "ss", "shadowsocks" -> Protocols.SHADOWSOCKS
            "vmess" -> Protocols.VMESS
            "vless" -> Protocols.VLESS
            "trojan" -> Protocols.TROJAN
            "hysteria2", "hy2" -> Protocols.HYSTERIA2
            "tuic" -> Protocols.TUIC
            else -> return null
        }
        val secret = when (type) {
            Protocols.VMESS, Protocols.VLESS -> map["uuid"]
            Protocols.TUIC -> {
                val uuid = map["uuid"] ?: return null
                val password = map["password"] ?: return null
                "$uuid:$password"
            }
            else -> map["password"]
        } ?: return null
        val network = map["network"]?.trim()?.lowercase()?.ifBlank { null }
        val rawPath = map["ws-opts.path"] ?: map["path"] ?: map["ws-path"] ?: map["grpc-opts.grpc-service-name"] ?: map["grpc-service-name"] ?: map["service-name"] ?: map["serviceName"]
        val (cleanPath, edFromPath, edHdrFromPath) = if (network == "ws") {
            splitWsEarlyData(rawPath)
        } else {
            Triple(rawPath, null, null)
        }
        val maxEarlyData = (map["ws-opts.max-early-data"] ?: map["max-early-data"])?.toIntOrNull() ?: edFromPath
        val earlyDataHeader = map["ws-opts.early-data-header-name"] ?: map["early-data-header-name"] ?: edHdrFromPath
        val rawHost = map["headers.Host"] ?: map["headers.host"] ?: map["host"] ?: map["Host"]
        val sni = map["sni"] ?: map["servername"] ?: if (network == "ws" || network == "httpupgrade") rawHost else null
        val host = rawHost ?: if (network == "ws" || network == "httpupgrade") sni else null
        val realityPublicKey = map["reality-opts.public-key"] ?: map["public-key"] ?: map["public_key"] ?: map["pbk"]
        val realityShortId = map["reality-opts.short-id"] ?: map["short-id"] ?: map["short_id"] ?: map["sid"]
        val tls = map["tls"].equals("true", true) ||
            map["tls"] == "1" ||
            type == Protocols.TROJAN ||
            type == Protocols.HYSTERIA2 ||
            type == Protocols.TUIC ||
            !map["sni"].isNullOrBlank() ||
            !realityPublicKey.isNullOrBlank()
        return factory.create(
            name = map["name"].orEmpty(),
            protocol = type,
            server = map["server"].orEmpty(),
            port = map["port"]?.toIntOrNull() ?: return null,
            secret = secret,
            method = map["cipher"] ?: map["method"],
            network = network,
            path = cleanPath,
            host = host,
            sni = sni,
            alpn = map["alpn"],
            flow = map["flow"],
            congestion = map["congestion-control"] ?: map["congestion_control"],
            tls = tls,
            insecureRequested = map["skip-cert-verify"].equals("true", true),
            realityPublicKey = realityPublicKey,
            realityShortId = realityShortId,
            clientFingerprint = map["client-fingerprint"] ?: map["fingerprint"],
            alterId = map["alterId"]?.toIntOrNull() ?: map["alter-id"]?.toIntOrNull() ?: map["aid"]?.toIntOrNull() ?: 0,
            obfs = map["obfs"],
            obfsPassword = map["obfs-password"] ?: map["obfs_password"],
            maxEarlyData = maxEarlyData,
            earlyDataHeaderName = earlyDataHeader,
        )
    }
}

internal fun parseFlowMap(text: String): Map<String, String> {
    val body = text.trim().removePrefix("{").removeSuffix("}")
    val map = LinkedHashMap<String, String>()
    val token = StringBuilder()
    var key: String? = null
    var quote: Char? = null
    var index = 0
    fun finishValue() {
        val currentKey = key ?: return
        map[currentKey] = unquote(token.toString().trim())
        token.setLength(0)
        key = null
    }
    while (index < body.length) {
        val char = body[index]
        if (quote != null) {
            if (char == quote) {
                quote = null
            } else {
                token.append(char)
            }
            index += 1
            continue
        }
        when (char) {
            '"', '\'' -> quote = char
            ':' -> if (key == null) {
                key = token.toString().trim()
                token.setLength(0)
            } else {
                token.append(char)
            }
            ',' -> finishValue()
            else -> token.append(char)
        }
        index += 1
    }
    if (key != null) finishValue()
    return map
}

internal fun unquote(value: String): String {
    val trimmed = value.trim()
    if (trimmed.length >= 2 &&
        ((trimmed.first() == '"' && trimmed.last() == '"') || (trimmed.first() == '\'' && trimmed.last() == '\''))
    ) {
        return trimmed.substring(1, trimmed.length - 1)
    }
    return trimmed
}
