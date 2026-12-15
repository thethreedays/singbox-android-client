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
    /**
     * 订阅后台刷新间隔，单位小时。0 表示关闭。
     * 默认不在后台联系订阅服务器，避免用户还没选择就定期把订阅地址发出去。
     */
    val subscriptionUpdateHours: Int = 0,
    /** 打开应用、查看订阅和日志前要生物识别或设备凭据。默认关闭。 */
    val appLock: Boolean = false,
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
    /** 用户明确添加的规则集。空列表表示全隧道，没有任何直连或拦截规则。 */
    val ruleSets: List<StoredRuleSet> = emptyList(),
)

/**
 * 已经交给用户确认过的规则集。文件本体在应用私有目录，这里只记元数据。
 * [sha256Pin] 为空表示还没钉住；更新时仍会计算哈希，但对不上固定值就拒绝新文件。
 */
@Serializable
data class StoredRuleSet(
    val id: String,
    val tag: String,
    val title: String,
    val httpsUrl: String,
    val outbound: String,
    val sha256Pin: String? = null,
    val observedSha256: String? = null,
    val intervalHours: Int = 24,
    val updatedAtEpochMs: Long = 0,
    val fileName: String? = null,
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
 *
 * 出站可以是 proxy、block 或 direct，但 direct 必须是用户自己添加的。
 * 默认一份都不带，所以没人确认之前流量仍然全部进 proxy。
 * [localPath] 有值时，核心读的是已经校验过哈希的本地文件，不再自己去拉远程地址。
 */
data class BinaryRuleSet(
    val tag: String,
    val httpsUrl: String,
    val outbound: String = "proxy",
    val localPath: String? = null,
) {
    init {
        require(tag.matches(TAG)) { "规则集标签不合法" }
        require(httpsUrl.startsWith("https://")) { "规则集必须走 HTTPS" }
        require(httpsUrl.substringBefore('?').endsWith(".srs")) { "规则集必须是 .srs" }
        require(outbound in OUTBOUNDS) { "规则集出站只能是 proxy、direct 或 block" }
        if (localPath != null) {
            require(!localPath.contains("..")) { "规则集路径不合法" }
        }
    }

    private companion object {
        val TAG = Regex("[A-Za-z0-9_-]{1,32}")
        val OUTBOUNDS = setOf("proxy", "direct", "block")
    }
}

class SubscriptionParseException(message: String) : IllegalArgumentException(message)

class SubscriptionTooLargeException(val limitBytes: Int) :
    IllegalArgumentException("订阅超过 $limitBytes 字节，已拒绝")
