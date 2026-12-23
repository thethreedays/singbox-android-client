package io.github.thethreedays.singboxclient.subscription

import kotlinx.serialization.Serializable

object Protocols {
    const val VLESS = "vless"
    const val VMESS = "vmess"
    const val TROJAN = "trojan"
    const val SHADOWSOCKS = "shadowsocks"
    const val HYSTERIA2 = "hysteria2"
    const val TUIC = "tuic"
    const val WIREGUARD = "wireguard"

    val PROXY = setOf(VLESS, VMESS, TROJAN, SHADOWSOCKS, HYSTERIA2, TUIC, WIREGUARD)

    /** sing-box 1.14 的 uTLS 指纹。off 表示不写 utls。 */
    val FINGERPRINTS = setOf("chrome", "firefox", "edge", "safari", "ios", "android", "360", "qq", "random", "randomized", "off")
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
    /** Reality 公钥。sing-box 1.14 要求 Reality 客户端必须同时开启 uTLS。 */
    val realityPublicKey: String? = null,
    val realityShortId: String? = null,
    /** 单个节点自己的指纹。空则用配置里的全局选择。 */
    val clientFingerprint: String? = null,
    /** WireGuard 接口地址，例如 10.0.0.2/32。1.14 里它是 endpoint，不是 outbound。 */
    val localAddress: String? = null,
    val peerPublicKey: String? = null,
    val preSharedKey: String? = null,
    /**
     * Hysteria2 端口跳跃，形如 20000:50000。
     * 只有用户打开跳跃开关才写进配置。单端口更兼容，所以默认不用这段。
     */
    val hopPorts: String? = null,
    /** 旧版 VMess 的 alterId。0 是现行默认，非 0 才写进节点身份。 */
    val alterId: Int = 0,
    /** Hysteria2 混淆类型，例如 salamander。空表示节点没有混淆。 */
    val obfs: String? = null,
    /** Hysteria2 混淆密码。只跟节点走，不写进 toString。 */
    val obfsPassword: String? = null,
    /** WebSocket 0-RTT early data（例如 EdgeTunnel 的 ?ed=2560）。 */
    val maxEarlyData: Int? = null,
    val earlyDataHeaderName: String? = null,
    /** 节点自带的 ECH 参数（例如 cloudflare-ech.com+https://...）。 */
    val echEnabled: Boolean = false,
    val echQueryServerName: String? = null,
    /** 节点级 TLS 分片标记。 */
    val tlsFragment: Boolean = false,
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
    /** 打开应用、查看订阅和日志前要生物识别或设备凭据。默认关闭。新数据写在配置册上，这里只为读旧文件。 */
    val appLock: Boolean = false,
    /**
     * uTLS 指纹。默认 chrome，和原来写死的行为一致。
     * off 表示不模仿浏览器。Hysteria2 / TUIC 走 QUIC，生成时不会套 uTLS。
     */
    val utlsFingerprint: String = "chrome",
    /**
     * ECH 默认关闭。打开后核心会用 DoH 去查 HTTPS 记录，查询里带有目标域名。
     * 查询走我们自己的加密 DNS，但域名仍会交给那台 DoH。要用户自己打开。
     */
    val ech: Boolean = false,
    /**
     * 默认带上 X25519MLKEM768。这是 sing-box 1.13 起的默认曲线之一，关掉才会从列表里拿掉。
     */
    val postQuantum: Boolean = true,
    /**
     * 分流 DNS 默认关闭。打开后，中国大陆域名走国内 DoH 且 detour 为 direct，
     * 其余走境外 DoH 且 detour 为 proxy。两边都看不到对方的查询。
     * 没有本地的 geosite-cn 规则集时，生成器不会启用，避免把全部查询送给国内解析。
     */
    val splitDns: Boolean = false,
    val domesticDohIp: String = "223.5.5.5",
    val domesticDohName: String = "dns.alidns.com",
    /** TLS 分片和记录分片默认关闭。它们改变握手外形，部分服务器会直接断开。 */
    val tlsFragment: Boolean = false,
    val recordFragment: Boolean = false,
    /** 多路复用填充默认关闭。只加在 TCP 代理上，QUIC 协议不写。 */
    val muxPadding: Boolean = false,
    /** 阻断 UDP 443，让浏览器退回 TCP，避免 QUIC 走另一条路径。默认关闭。 */
    val blockQuic: Boolean = false,
    /** 使用节点里已有的端口范围。没有范围时不编造，编造会连不上。 */
    val portHop: Boolean = false,
    /** TCP Fast Open 和 Multipath TCP 默认关闭。不是每条路径都支持，打开可能让握手失败。 */
    val tcpFastOpen: Boolean = false,
    val multipathTcp: Boolean = false,
    /** 0 表示不写。Hysteria2 没填带宽时用核心自己的默认，不替用户猜一条带宽。 */
    val hysteriaUpMbps: Int = 0,
    val hysteriaDownMbps: Int = 0,
    /**
     * 全局模式默认关闭。打开后不再按规则直连，流量都进 proxy。
     * DNS 劫持和拦截规则仍保留，避免查询和被拦域名漏出去。
     */
    val globalMode: Boolean = false,
    /**
     * TUN 全隧道默认开启。关掉后只在本机开 mixed 代理，不建虚拟网卡，也不改系统路由。
     * 旧配置没有这个字段时仍按全隧道读入，安全默认不变。
     */
    val tunEnabled: Boolean = true,
    /**
     * 局域网共享默认关闭。打开后才在 0.0.0.0 上开 mixed 入站，
     * 同一网络里的设备才能把代理指过来。默认关掉，安全基线不变。
     */
    val shareLan: Boolean = false,
    /** 共享端口。只在 [shareLan] 打开时写入配置。 */
    val shareLanPort: Int = 10808,
    /**
     * 订阅拉取默认自动：先直连，失败且隧道或本地代理可用时再走代理。
     * 仅直连和仅代理都按用户选择，失败时不偷偷改道。
     */
    val subscriptionFetchMode: String = FetchPolicy.AUTO,
    /** 订阅 User-Agent。默认用本应用自己的标识，需要时再换成 sing-box 或 clash-meta。 */
    val subscriptionUserAgent: String = FetchPolicy.UA_DEFAULT,
    /** 延迟探测地址。必须是 HTTPS，默认仍是原来的 gstatic 204。 */
    val urlTestUrl: String = LatencyEndpoint.GOOGLE,
    /**
     * 加密 DNS 上游。空或默认值保持原来的 Cloudflare DoH。
     * 只接受 https:// 与 tls://，明文 DNS 在写入前就会被拒绝。
     */
    val dnsUpstream: String = DnsUpstream.CLOUDFLARE,
    /** TUN MTU。默认 9000 与官方 Android 一致，弱网或特定 OEM 内核可下调至 1400/1500。 */
    val tunMtu: Int = 9000,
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
    /** 来自 Subscription-Userinfo。没有这个头时保持空，界面不画进度条。 */
    val uploadBytes: Long = 0,
    val downloadBytes: Long = 0,
    val totalBytes: Long = 0,
    val expireEpochSec: Long? = null,
    /** 空表示跟随当前配置的全局拉取方式。 */
    val fetchMode: String = "",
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
    /** 入口在前、出口在后。少于 2 个节点时不写 detour。 */
    val chain: List<String> = emptyList(),
    val groups: List<PolicyGroup> = emptyList(),
    /** 收藏的节点 id。只影响排序，不改变选中的出站。 */
    val favoriteIds: List<String> = emptyList(),
    /** 置顶的节点 id。列表最上面单独一组，刷新订阅后仍然保留。 */
    val pinnedNodeIds: List<String> = emptyList(),
    /** 当前启用的策略组。空表示按节点或自动选择。 */
    val activeGroupId: String? = null,
    /** 用户规则。默认空，所以仍然是全隧道。 */
    val customRules: List<CustomRule> = emptyList(),
    val hosts: List<HostOverride> = emptyList(),
    /** 原始配置默认关闭。关闭时生成器忽略这段文本。 */
    val useRawConfig: Boolean = false,
    val rawConfig: String = "",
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
    /** 跳过原因给界面看。不含服务器或密钥。 */
    val skipReasons: List<String> = emptyList(),
)

internal object Transports {
    const val XHTTP_REASON = "不支持 xhttp 传输"

    fun rejected(network: String?): Boolean {
        val type = network?.trim()?.lowercase().orEmpty()
        return type == "xhttp" || type == "splithttp"
    }

    fun pathOf(values: Map<String, String>): String? =
        values["path"] ?: values["serviceName"] ?: values["service-name"] ?: values["service_name"]
            ?: values["grpc-service-name"]
}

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
        require(outbound.matches(TAG)) { "规则集出站只能是 proxy、direct、block 或策略组标签" }
        if (localPath != null) {
            require(!localPath.contains("..")) { "规则集路径不合法" }
        }
    }

    private companion object {
        val TAG = Regex("[A-Za-z0-9_-]{1,32}")
    }
}

/**
 * 策略组。urltest 用核心自己的探测。fallback 写成 selector，默认项由应用按顺序选第一个测通的节点。
 * loadbalance 不写进配置：sing-box 1.14.9 没有这种出站，编一个假 type 会让核心拒绝启动。
 */
@Serializable
data class PolicyGroup(
    val id: String,
    val name: String,
    val kind: String,
    val nodeIds: List<String> = emptyList(),
    val toleranceMs: Int = 50,
    val activeNodeId: String? = null,
) {
    val tag: String get() = "g-" + id.take(14)

    init {
        require(kind in KINDS) { "策略组类型不认识" }
        require(id.matches(ID)) { "策略组 id 不合法" }
    }

    companion object {
        const val URLTEST = "urltest"
        const val FALLBACK = "fallback"
        const val LOAD_BALANCE = "loadbalance"
        val KINDS = setOf(URLTEST, FALLBACK, LOAD_BALANCE)
        private val ID = Regex("[0-9a-f]{8,32}")
    }
}

class SubscriptionParseException(message: String) : IllegalArgumentException(message)

class SubscriptionTooLargeException(val limitBytes: Int) :
    IllegalArgumentException("订阅超过 $limitBytes 字节，已拒绝")
