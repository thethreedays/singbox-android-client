package io.github.thethreedays.singboxclient.subscription

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 只抽出代理出站。用户导入的整份配置里，DNS 和路由一律不用：
 * 那些字段经常带着 insecure、直连和明文 DNS，安全默认必须由本应用重写。
 */
internal object SingBoxJsonParser {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(text: String, factory: NodeFactory = NodeFactory()): ParseResult {
        val element = json.parseToJsonElement(text)
        val outbounds = when (element) {
            is JsonArray -> element
            is JsonObject -> element["outbounds"]?.jsonArray ?: JsonArray(emptyList())
            else -> return ParseResult(emptyList(), 0)
        }
        val endpoints = (element as? JsonObject)?.get("endpoints") as? JsonArray ?: JsonArray(emptyList())
        val nodes = LinkedHashMap<String, ProxyNode>()
        var skipped = 0
        val reasons = LinkedHashSet<String>()
        for (item in outbounds) {
            val obj = item as? JsonObject
            if (obj == null) {
                skipped += 1
                continue
            }
            val transportType = (obj["transport"] as? JsonObject)?.string("type")
            if (Transports.rejected(transportType)) {
                skipped += 1
                reasons += Transports.XHTTP_REASON
                continue
            }
            val node = toNode(obj, factory)
            if (node == null) {
                val type = obj.string("type")
                if (type != null && type !in SKIP) skipped += 1
            } else {
                nodes.putIfAbsent(node.id, node)
            }
        }
        for (item in endpoints) {
            val obj = item as? JsonObject ?: continue
            val node = endpointToNode(obj, factory)
            if (node != null) nodes.putIfAbsent(node.id, node)
        }
        return ParseResult(nodes.values.toList(), skipped, reasons.toList())
    }

    private fun endpointToNode(obj: JsonObject, factory: NodeFactory): ProxyNode? {
        if (obj.string("type")?.lowercase() != Protocols.WIREGUARD) return null
        val peer = (obj["peers"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        val server = peer.string("address") ?: return null
        val port = peer.int("port") ?: 51820
        val privateKey = obj.string("private_key") ?: return null
        val addr = (obj["address"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.joinToString(",")
        return factory.create(
            name = obj.string("tag").orEmpty(),
            protocol = Protocols.WIREGUARD,
            server = server,
            port = port,
            secret = privateKey,
            localAddress = addr,
            peerPublicKey = peer.string("public_key"),
            preSharedKey = peer.string("pre_shared_key"),
        )
    }

    private fun toNode(obj: JsonObject, factory: NodeFactory): ProxyNode? {
        val type = obj.string("type") ?: return null
        if (type !in Protocols.PROXY) return null
        val tls = obj["tls"] as? JsonObject
        val reality = tls?.get("reality") as? JsonObject
        val transport = obj["transport"] as? JsonObject
        val obfs = obj["obfs"] as? JsonObject
        val secret = when (type) {
            Protocols.SHADOWSOCKS, Protocols.TROJAN, Protocols.HYSTERIA2 -> obj.string("password")
            Protocols.TUIC -> {
                val uuid = obj.string("uuid") ?: return null
                val password = obj.string("password") ?: return null
                "$uuid:$password"
            }
            else -> obj.string("uuid")
        } ?: return null
        val network = transport?.string("type")?.lowercase()
        val rawPath = transport?.string("path") ?: transport?.string("service_name")
        val (cleanPath, edFromPath, edHdrFromPath) = if (network == "ws") {
            splitWsEarlyData(rawPath)
        } else {
            Triple(rawPath, null, null)
        }
        val maxEarlyData = transport?.int("max_early_data") ?: edFromPath
        val earlyDataHeader = transport?.string("early_data_header_name") ?: edHdrFromPath
        val host = when (val h = transport?.get("host")) {
            is JsonPrimitive -> h.contentOrNull?.trim()?.ifBlank { null }
            is JsonArray -> (h.firstOrNull() as? JsonPrimitive)?.contentOrNull?.trim()?.ifBlank { null }
            else -> null
        } ?: headerHost(transport)
        val echObj = tls?.get("ech") as? JsonObject
        val echEnabled = echObj?.boolean("enabled") == true
        val echQsn = echObj?.string("query_server_name")
        return factory.create(
            name = obj.string("tag").orEmpty(),
            protocol = type,
            server = obj.string("server").orEmpty(),
            port = obj.int("server_port") ?: return null,
            secret = secret,
            method = obj.string("method") ?: obj.string("security"),
            network = network,
            path = cleanPath,
            host = host,
            sni = tls?.string("server_name"),
            alpn = (tls?.get("alpn") as? JsonArray)?.joinToString(",") { it.jsonPrimitive.content },
            flow = obj.string("flow"),
            congestion = obj.string("congestion_control"),
            tls = tls?.boolean("enabled") == true || type == Protocols.HYSTERIA2 || type == Protocols.TUIC ||
                reality?.string("public_key") != null,
            insecureRequested = tls?.boolean("insecure") == true,
            realityPublicKey = reality?.string("public_key"),
            realityShortId = reality?.string("short_id"),
            clientFingerprint = (tls?.get("utls") as? JsonObject)?.string("fingerprint"),
            alterId = obj.int("alter_id") ?: 0,
            obfs = obfs?.string("type") ?: obj.string("obfs"),
            obfsPassword = obfs?.string("password") ?: obj.string("obfs-password"),
            maxEarlyData = maxEarlyData,
            earlyDataHeaderName = earlyDataHeader,
            echEnabled = echEnabled,
            echQueryServerName = echQsn,
            tlsFragment = tls?.boolean("fragment") == true,
        )
    }

    private fun headerHost(transport: JsonObject?): String? {
        val headers = transport?.get("headers") as? JsonObject ?: return null
        return headers.string("Host") ?: headers.string("host")
    }

    private val SKIP = setOf("direct", "block", "dns", "selector", "urltest", "group")
}

private fun JsonObject.string(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.ifBlank { null }

private fun JsonObject.int(key: String): Int? {
    val primitive = this[key] as? JsonPrimitive ?: return null
    return primitive.intOrNull ?: primitive.contentOrNull?.toIntOrNull()
}

private fun JsonObject.boolean(key: String): Boolean? {
    val primitive = this[key] as? JsonPrimitive ?: return null
    return when (primitive.contentOrNull) {
        "true" -> true
        "false" -> false
        else -> null
    }
}
