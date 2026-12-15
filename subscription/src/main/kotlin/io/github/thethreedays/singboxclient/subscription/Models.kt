package io.github.thethreedays.singboxclient.subscription

import kotlinx.serialization.Serializable

object Protocols {
    const val VLESS = "vless"
    const val VMESS = "vmess"
    const val TROJAN = "trojan"
    const val SHADOWSOCKS = "shadowsocks"
    const val HYSTERIA2 = "hysteria2"
    const val TUIC = "tuic"

    val PROXY = setOf(VLESS, VMESS, TROJAN, SHADOWSOCKS, HYSTERIA2, TUIC)
}

/**
 * 节点。密钥只放在 [secret]，[toString] 不包含它，避免列表和异常信息把密码带出去。
 * [id] 是规范字段的哈希，同样的节点在多次导入里保持同一个 id，延迟记录才能续上。
 */
@Serializable
data class ProxyNode(
    val id: String,
    val name: String,
    val protocol: String,
    val server: String,
    val port: Int,
    val secret: String,
    val method: String? = null,
    val network: String? = null,
    val path: String? = null,
    val host: String? = null,
    val sni: String? = null,
    val alpn: String? = null,
    val flow: String? = null,
    val congestion: String? = null,
    val tls: Boolean = false,
    /** 分享链接要求跳过证书校验。生成配置时仍然拒绝，见 [ConfigGenerator]。 */
    val insecureRequested: Boolean = false,
) {
    /** 给 sing-box 用的出站标签。取哈希前缀，日志里出现标签时看不出密码。 */
    val tag: String get() = "n-" + id.take(16)

    override fun toString(): String = "ProxyNode(id=$id, protocol=$protocol, port=$port)"
}

@Serializable
data class UserSettings(
    /** 默认关闭。FakeIP 一旦和排除路由配错，应用会拿着 198.18.0.0/15 往外连。 */
    val fakeIp: Boolean = false,
    /** 两条加密 DNS 并行，谁先给出可用答案用谁。默认开启，因为两条都是 DoH，不牺牲加密。 */
    val dnsRace: Boolean = true,
)

@Serializable
data class StoredSubscription(
    val id: String,
    val name: String,
    val url: String? = null,
    val etag: String? = null,
    val lastModified: String? = null,
    val nodeIds: List<String> = emptyList(),
    val updatedAtEpochMs: Long = 0,
)

@Serializable
data class ProfileSnapshot(
    val subscriptions: List<StoredSubscription> = emptyList(),
    val nodes: List<ProxyNode> = emptyList(),
    val selectedNodeId: String? = null,
    val autoSelect: Boolean = false,
    val recommendedNodeId: String? = null,
    val settings: UserSettings = UserSettings(),
    /** 按节点 id 存的平滑延迟。不是密钥，但和配置放在同一个加密文件里，少一个明文侧写。 */
    val ewmaMs: Map<String, Double> = emptyMap(),
)

data class ParseResult(
    val nodes: List<ProxyNode>,
    val skipped: Int,
)

data class MergeStats(
    val added: Int,
    val removed: Int,
    val unchanged: Int,
)

/**
 * 只接受二进制规则集。JSON / geosite 文本要在内存里展开成巨大的域名表，
 * .srs 用 sing-box 自己的域名匹配结构，体积和匹配都更省。
 * 出站只允许 proxy 或 block，不允许 direct，避免规则把全隧道打穿。
 */
data class BinaryRuleSet(
    val tag: String,
    val httpsUrl: String,
    val outbound: String = "proxy",
) {
    init {
        require(tag.matches(TAG)) { "规则集标签不合法" }
        require(httpsUrl.startsWith("https://")) { "规则集必须走 HTTPS" }
        require(httpsUrl.substringBefore('?').endsWith(".srs")) { "规则集必须是 .srs" }
        require(outbound == "proxy" || outbound == "block") {
            "规则集不能把流量送到 direct"
        }
    }

    private companion object {
        val TAG = Regex("[A-Za-z0-9_-]{1,32}")
    }
}

class SubscriptionParseException(message: String) : IllegalArgumentException(message)

class SubscriptionTooLargeException(val limitBytes: Int) :
    IllegalArgumentException("订阅超过 $limitBytes 字节，已拒绝")
