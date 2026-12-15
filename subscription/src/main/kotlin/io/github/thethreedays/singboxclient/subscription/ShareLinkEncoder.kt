package io.github.thethreedays.singboxclient.subscription

import java.net.URLEncoder
import java.util.Base64

/**
 * 把节点编回分享链接，只为二维码。调用方必须先告诉用户这里面有密钥。
 * 不写日志。WireGuard 在 1.14 是 endpoint，没有通用分享链接，这里不编。
 */
object ShareLinkEncoder {
    fun encode(node: ProxyNode): String? {
        val name = URLEncoder.encode(node.name, Charsets.UTF_8)
        return when (node.protocol) {
            Protocols.VLESS -> standard("vless", node, name, uuid = true)
            Protocols.TROJAN -> standard("trojan", node, name, uuid = false)
            Protocols.HYSTERIA2 -> standard("hysteria2", node, name, uuid = false)
            Protocols.TUIC -> {
                val user = URLEncoder.encode(node.secret, Charsets.UTF_8)
                "tuic://$user@${host(node)}:${node.port}?${query(node)}#$name"
            }
            Protocols.SHADOWSOCKS -> {
                val user = Base64.getEncoder().encodeToString("${node.method ?: "aes-256-gcm"}:${node.secret}".toByteArray())
                "ss://$user@${host(node)}:${node.port}#$name"
            }
            Protocols.VMESS -> null
            else -> null
        }
    }

    private fun standard(scheme: String, node: ProxyNode, name: String, uuid: Boolean): String {
        val user = URLEncoder.encode(node.secret, Charsets.UTF_8)
        return "$scheme://$user@${host(node)}:${node.port}?${query(node, uuid)}#$name"
    }

    private fun host(node: ProxyNode): String {
        return if (node.server.contains(':') && !node.server.startsWith('[')) "[${node.server}]" else node.server
    }

    private fun query(node: ProxyNode, vless: Boolean = false): String {
        val parts = LinkedHashMap<String, String>()
        if (node.realityPublicKey != null) {
            parts["security"] = "reality"
            parts["pbk"] = node.realityPublicKey
            node.realityShortId?.let { parts["sid"] = it }
        } else if (node.tls || node.protocol == Protocols.TROJAN || node.protocol == Protocols.HYSTERIA2) {
            parts["security"] = "tls"
        }
        node.sni?.let { parts["sni"] = it }
        node.network?.let { parts["type"] = it }
        node.path?.let { parts["path"] = it }
        node.host?.let { parts["host"] = it }
        node.flow?.let { parts["flow"] = it }
        node.alpn?.let { parts["alpn"] = it }
        node.clientFingerprint?.let { parts["fp"] = it }
        node.congestion?.let { parts["congestion_control"] = it }
        if (!vless && parts.isEmpty()) return ""
        return parts.entries.joinToString("&") { (key, value) ->
            "$key=${URLEncoder.encode(value, Charsets.UTF_8)}"
        }
    }
}
