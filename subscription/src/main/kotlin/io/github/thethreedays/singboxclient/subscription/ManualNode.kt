package io.github.thethreedays.singboxclient.subscription

import java.util.Base64

/**
 * 手工节点先校验再入库。校验失败返回可读原因，不生成半份节点。
 * 密钥只活在草稿里，通过之后交给 [NodeFactory]，toString 不会带上它。
 */
data class NodeDraft(
    val name: String = "",
    val protocol: String = Protocols.VLESS,
    val server: String = "",
    val port: String = "",
    val secret: String = "",
    val method: String = "",
    val network: String = "",
    val path: String = "",
    val host: String = "",
    val sni: String = "",
    val alpn: String = "",
    val flow: String = "",
    val congestion: String = "",
    val tls: Boolean = true,
    val reality: Boolean = false,
    val realityPublicKey: String = "",
    val realityShortId: String = "",
    val clientFingerprint: String = "",
    val localAddress: String = "",
    val peerPublicKey: String = "",
    val preSharedKey: String = "",
    val password: String = "",
)

object ManualNode {
    private val UUID = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
    private val SHORT_ID = Regex("[0-9a-fA-F]{0,16}")
    private val METHODS = setOf(
        "aes-128-gcm",
        "aes-256-gcm",
        "chacha20-ietf-poly1305",
        "2022-blake3-aes-128-gcm",
        "2022-blake3-aes-256-gcm",
        "2022-blake3-chacha20-poly1305",
    )

    fun problems(draft: NodeDraft): List<String> {
        val errors = ArrayList<String>()
        if (draft.protocol !in Protocols.PROXY) errors += "协议不支持"
        if (draft.server.isBlank()) errors += "服务器是空的"
        val port = draft.port.toIntOrNull()
        if (port == null || port !in 1..65535) errors += "端口不在 1 到 65535"
        when (draft.protocol) {
            Protocols.VLESS, Protocols.VMESS -> {
                if (!UUID.matches(draft.secret.trim())) errors += "UUID 格式不对"
                if (draft.reality) {
                    if (!isKey(draft.realityPublicKey)) errors += "Reality 公钥必须是 32 字节的 Base64"
                    if (!SHORT_ID.matches(draft.realityShortId.trim())) errors += "Reality short id 必须是偶数位十六进制，最长 16"
                    if (draft.realityShortId.trim().length % 2 != 0) errors += "Reality short id 必须是偶数位"
                }
            }
            Protocols.TROJAN, Protocols.HYSTERIA2 -> if (draft.secret.isBlank()) errors += "密码是空的"
            Protocols.TUIC -> {
                if (!UUID.matches(draft.secret.trim())) errors += "UUID 格式不对"
                if (draft.password.isBlank()) errors += "TUIC 密码是空的"
            }
            Protocols.SHADOWSOCKS -> {
                if (draft.method.lowercase() !in METHODS) errors += "加密方式不在允许列表里"
                if (draft.secret.isBlank()) errors += "密码是空的"
            }
            Protocols.WIREGUARD -> {
                if (!isKey(draft.secret)) errors += "WireGuard 私钥必须是 32 字节的 Base64"
                if (!isKey(draft.peerPublicKey)) errors += "对端公钥必须是 32 字节的 Base64"
                if (draft.preSharedKey.isNotBlank() && !isKey(draft.preSharedKey)) errors += "预共享密钥必须是 32 字节的 Base64"
                if (!draft.localAddress.contains('/')) errors += "本地地址要写成地址加前缀，例如 10.0.0.2/32"
            }
        }
        if (draft.clientFingerprint.isNotBlank() && draft.clientFingerprint !in Protocols.FINGERPRINTS) {
            errors += "指纹不在允许列表里"
        }
        if (Transports.rejected(draft.network)) errors += Transports.XHTTP_REASON
        return errors
    }

    fun build(draft: NodeDraft): ProxyNode {
        val errors = problems(draft)
        if (errors.isNotEmpty()) throw SubscriptionParseException(errors.first())
        val secret = when (draft.protocol) {
            Protocols.TUIC -> "${draft.secret.trim()}:${draft.password}"
            else -> draft.secret.trim()
        }
        return NodeFactory().create(
            name = draft.name,
            protocol = draft.protocol,
            server = draft.server,
            port = draft.port.toInt(),
            secret = secret,
            method = draft.method.ifBlank { null },
            network = draft.network.ifBlank { null },
            path = draft.path.ifBlank { null },
            host = draft.host.ifBlank { null },
            sni = draft.sni.ifBlank { null },
            alpn = draft.alpn.ifBlank { null },
            flow = draft.flow.ifBlank { null },
            congestion = draft.congestion.ifBlank { null },
            tls = draft.tls || draft.reality || draft.protocol in setOf(Protocols.TROJAN, Protocols.HYSTERIA2, Protocols.TUIC),
            realityPublicKey = draft.realityPublicKey.trim().ifBlank { null },
            realityShortId = draft.realityShortId.trim().ifBlank { null },
            clientFingerprint = draft.clientFingerprint.ifBlank { null },
            localAddress = draft.localAddress.trim().ifBlank { null },
            peerPublicKey = draft.peerPublicKey.trim().ifBlank { null },
            preSharedKey = draft.preSharedKey.trim().ifBlank { null },
        ) ?: throw SubscriptionParseException("节点字段不完整")
    }

    fun isKey(value: String): Boolean {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return false
        val padded = when (trimmed.length % 4) {
            2 -> "$trimmed=="
            3 -> "$trimmed="
            else -> trimmed
        }
        val decoded = try {
            Base64.getDecoder().decode(padded)
        } catch (_: IllegalArgumentException) {
            try {
                Base64.getUrlDecoder().decode(padded)
            } catch (_: IllegalArgumentException) {
                return false
            }
        }
        return decoded.size == 32
    }
}
