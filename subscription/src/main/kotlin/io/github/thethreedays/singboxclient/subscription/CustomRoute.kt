package io.github.thethreedays.singboxclient.subscription

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * 用户自己写的域名或 IP 规则。只接受 proxy、direct、block。
 * 主机覆盖只给合法 IP，写成 DNS 的预定义答案，不改系统 hosts 文件。
 */
@Serializable
data class CustomRule(val match: String, val outbound: String)

@Serializable
data class HostOverride(val name: String, val address: String)

object CustomRoutes {
    fun ruleOk(rule: CustomRule): Boolean {
        if (rule.outbound !in OUTBOUNDS) return false
        return domainOk(rule.match) || ipOk(rule.match)
    }

    fun hostOk(host: HostOverride): Boolean = domainOk(host.name) && ipOk(host.address) && !host.address.contains('/')

    fun isIp(match: String): Boolean = ipOk(match)

    private fun domainOk(value: String): Boolean {
        if (value.length !in 1..253) return false
        if (value.any { it.isWhitespace() || it == '/' || it == '@' || it == ':' }) return false
        return value.contains('.')
    }

    private fun ipOk(value: String): Boolean {
        val body = value.substringBefore('/')
        val prefix = value.substringAfter('/', "")
        val v4 = body.matches(Regex("^(?:\\d{1,3}\\.){3}\\d{1,3}$")) && body.split('.').all { octet ->
            val number = octet.toIntOrNull() ?: return false
            number in 0..255 && (octet.length == 1 || octet.first() != '0')
        }
        if (v4) {
            if (prefix.isEmpty()) return true
            val bits = prefix.toIntOrNull() ?: return false
            return bits in 0..32
        }
        if (!body.contains(':') || body.any { it.isWhitespace() }) return false
        val validV6 = runCatching {
            java.net.InetAddress.getByName(body.removePrefix("[").removeSuffix("]")) is java.net.Inet6Address
        }.getOrDefault(false)
        if (!validV6) return false
        if (prefix.isEmpty()) return true
        val bits = prefix.toIntOrNull() ?: return false
        return bits in 0..128
    }

    private val OUTBOUNDS = setOf("proxy", "direct", "block")
}

/**
 * 原始配置默认不用。打开之后必须是 JSON、带出站，并且任何 insecure 都不能是 true。
 * 除此之外的安全默认，原始模式可以绕过。这是用户明确打开的。
 */
object RawConfig {
    private val json = Json { ignoreUnknownKeys = true }

    fun accept(text: String): String? {
        if (text.length !in 2..512_000) return null
        val root = try {
            json.parseToJsonElement(text) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: return null
        val outbounds = root["outbounds"] as? JsonArray ?: return null
        if (outbounds.isEmpty()) return null
        if (containsInsecure(root)) return null
        return text
    }

    private fun containsInsecure(element: JsonElement): Boolean = when (element) {
        is JsonObject -> {
            val flag = element["insecure"]
            (flag is JsonPrimitive && flag.booleanOrNull == true) || element.values.any { containsInsecure(it) }
        }
        is JsonArray -> element.any { containsInsecure(it) }
        else -> false
    }
}
