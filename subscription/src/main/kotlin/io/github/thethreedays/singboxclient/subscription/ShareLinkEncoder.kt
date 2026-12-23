package io.github.thethreedays.singboxclient.subscription

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.URLEncoder
import java.util.Base64

/**
 * 把节点编回分享链接，只为二维码。调用方必须先告诉用户这里面有密钥。
 * 不写日志。WireGuard 在 1.14 是 endpoint，没有通用分享链接，这里不编。
 */
object ShareLinkEncoder {
    const val HIDDEN_NAME = "Hangxian"

    fun blockedReason(node: ProxyNode): String? = when (node.protocol) {
        Protocols.WIREGUARD -> "WireGuard 含私钥，不能生成二维码"
        Protocols.VLESS, Protocols.VMESS, Protocols.TROJAN, Protocols.SHADOWSOCKS, Protocols.HYSTERIA2, Protocols.TUIC -> null
        else -> "这个协议没有分享链接"
    }

    fun encode(node: ProxyNode, hideName: Boolean = false): String? {
        if (blockedReason(node) != null) return null
        val label = if (hideName) HIDDEN_NAME else node.name
        val name = encodeComponent(label)
        return when (node.protocol) {
            Protocols.VLESS -> standard("vless", node, name, uuid = true)
            Protocols.TROJAN -> standard("trojan", node, name, uuid = false)
            Protocols.HYSTERIA2 -> standard("hysteria2", node, name, uuid = false)
            Protocols.TUIC -> tuic(node, name)
            Protocols.SHADOWSOCKS -> shadowsocks(node, name)
            Protocols.VMESS -> vmess(node, label)
            else -> null
        }
    }

    private fun standard(scheme: String, node: ProxyNode, name: String, uuid: Boolean): String {
        val user = encodeComponent(node.secret)
        return "$scheme://$user@${host(node)}:${node.port}?${query(node, uuid)}#$name"
    }

    private fun tuic(node: ProxyNode, name: String): String {
        // 解析器要求 uuid:password。冒号留在中间，密码里的特殊字符单独编码。
        val uuid = encodeComponent(node.secret.substringBefore(':'))
        val password = encodeComponent(node.secret.substringAfter(':', ""))
        return "tuic://$uuid:$password@${host(node)}:${node.port}?${query(node)}#$name"
    }

    private fun shadowsocks(node: ProxyNode, name: String): String {
        // SIP002 用 URL 安全 Base64，并且去掉填充，旧客户端才认。
        val user = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("${node.method ?: "aes-256-gcm"}:${node.secret}".toByteArray())
        return "ss://$user@${host(node)}:${node.port}#$name"
    }

    private fun vmess(node: ProxyNode, label: String): String {
        val json = buildJsonObject {
            put("v", "2")
            put("ps", label)
            put("add", node.server)
            put("port", node.port.toString())
            put("id", node.secret)
            put("aid", node.alterId.toString())
            put("scy", node.method ?: "auto")
            put("net", node.network ?: "tcp")
            put("type", "none")
            node.host?.let { put("host", it) }
            pathWithEd(node)?.let { put("path", it) }
            if (node.tls) put("tls", "tls")
            node.sni?.let { put("sni", it) }
            node.alpn?.let { put("alpn", it) }
            node.clientFingerprint?.let { put("fp", it) }
            if (node.echEnabled) put("ech", node.echQueryServerName ?: "1")
        }.toString()
        val payload = Base64.getEncoder().encodeToString(json.toByteArray(Charsets.UTF_8))
        return "vmess://$payload"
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
        } else if (node.tls || node.protocol == Protocols.TROJAN || node.protocol == Protocols.HYSTERIA2 || node.protocol == Protocols.TUIC) {
            parts["security"] = "tls"
        }
        node.sni?.let { parts["sni"] = it }
        node.network?.let { parts["type"] = it }
        pathWithEd(node)?.let { parts["path"] = it }
        node.host?.let { parts["host"] = it }
        node.flow?.let { parts["flow"] = it }
        node.alpn?.let { parts["alpn"] = it }
        node.clientFingerprint?.let { parts["fp"] = it }
        if (node.echEnabled) parts["ech"] = node.echQueryServerName ?: "1"
        if (node.tlsFragment) parts["fragment"] = "1"
        node.congestion?.let { parts["congestion_control"] = it }
        node.hopPorts?.let { parts["mport"] = it }
        node.obfs?.let { parts["obfs"] = it }
        node.obfsPassword?.let { parts["obfs-password"] = it }
        // 只有节点自己要求跳过校验时才写回去。默认不把 insecure 编进分享链接。
        if (node.insecureRequested) parts["insecure"] = "1"
        if (!vless && parts.isEmpty()) return ""
        return parts.entries.joinToString("&") { (key, value) ->
            "$key=${encodeComponent(value)}"
        }
    }

    private fun encodeComponent(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8).replace("+", "%20")

    private fun pathWithEd(node: ProxyNode): String? {
        val base = node.path ?: node.maxEarlyData?.let { "/" } ?: return null
        val ed = node.maxEarlyData ?: return base
        if (ed <= 0 || base.contains("ed=")) return base
        val sep = if ('?' in base) '&' else '?'
        return "$base${sep}ed=$ed"
    }
}
