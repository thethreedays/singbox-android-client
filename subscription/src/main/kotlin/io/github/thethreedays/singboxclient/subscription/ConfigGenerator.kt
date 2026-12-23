package io.github.thethreedays.singboxclient.subscription

import io.github.thethreedays.singboxclient.core.CoreLimits
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.security.MessageDigest

/** Android 走 VpnService；Windows 走官方 sing-box 进程自己建的 TUN。安全字段相同，接口名不同。 */
enum class ConfigPlatform {
    ANDROID,
    WINDOWS,
}

/**
 * 生成 sing-box 1.14 配置。
 *
 * 即使用户导入的是一份完整配置，这里也只使用节点，隧道和 DNS 按安全默认重写。
 * 原样启动导入的 JSON 经常会带上 insecure、直连规则或明文 DNS。
 *
 * JSON 用紧凑编码，少分配、少字节。生成不是逐包热路径，但连接时会重复调用，
 * 所以结果交给 [ConfigCache]，参数不变就不再建这棵树。
 */
object ConfigGenerator {
    fun cacheKey(
        nodes: List<ProxyNode>,
        selectedNodeId: String?,
        autoSelect: Boolean,
        settings: UserSettings,
        ruleSets: List<BinaryRuleSet> = emptyList(),
        groups: List<PolicyGroup> = emptyList(),
        chain: List<String> = emptyList(),
        probeInterval: String = "3m",
        customRules: List<CustomRule> = emptyList(),
        hosts: List<HostOverride> = emptyList(),
        rawConfig: String = "",
        useRawConfig: Boolean = false,
        activeGroupId: String? = null,
        platform: ConfigPlatform = ConfigPlatform.ANDROID,
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")
        fun add(value: String) {
            digest.update(value.toByteArray(Charsets.UTF_8))
            digest.update(0)
        }
        nodes.forEach { add(it.id) }
        add(selectedNodeId.orEmpty())
        add(autoSelect.toString())
        add(settings.fakeIp.toString())
        add(settings.dnsRace.toString())
        add(settings.utlsFingerprint)
        add(settings.ech.toString())
        add(settings.postQuantum.toString())
        add(settings.splitDns.toString())
        add(settings.domesticDohIp)
        add(settings.domesticDohName)
        add(settings.tlsFragment.toString())
        add(settings.recordFragment.toString())
        add(settings.muxPadding.toString())
        add(settings.blockQuic.toString())
        add(settings.portHop.toString())
        add(settings.tcpFastOpen.toString())
        add(settings.multipathTcp.toString())
        add(settings.hysteriaUpMbps.toString())
        add(settings.hysteriaDownMbps.toString())
        add(settings.globalMode.toString())
        add(settings.tunEnabled.toString())
        add(settings.shareLan.toString())
        add(settings.shareLanPort.toString())
        add(settings.subscriptionFetchMode)
        add(settings.urlTestUrl)
        add(settings.dnsUpstream)
        add(settings.tunMtu.toString())
        add(activeGroupId.orEmpty())
        add(probeInterval)
        ruleSets.forEach {
            add(it.tag)
            add(it.httpsUrl)
            add(it.outbound)
            add(it.localPath.orEmpty())
        }
        groups.forEach {
            add(it.id)
            add(it.kind)
            add(it.nodeIds.joinToString(","))
            add(it.activeNodeId.orEmpty())
            add(it.toleranceMs.toString())
        }
        chain.forEach { add(it) }
        customRules.forEach {
            add(it.match)
            add(it.outbound)
        }
        hosts.forEach {
            add(it.name)
            add(it.address)
        }
        add(useRawConfig.toString())
        add(rawConfig)
        add(platform.name)
        return digest.digest().toHex()
    }

    fun generate(
        nodes: List<ProxyNode>,
        selectedNodeId: String?,
        autoSelect: Boolean,
        settings: UserSettings,
        ruleSets: List<BinaryRuleSet> = emptyList(),
        groups: List<PolicyGroup> = emptyList(),
        chain: List<String> = emptyList(),
        probeInterval: String = "3m",
        customRules: List<CustomRule> = emptyList(),
        hosts: List<HostOverride> = emptyList(),
        rawConfig: String = "",
        useRawConfig: Boolean = false,
        activeGroupId: String? = null,
        platform: ConfigPlatform = ConfigPlatform.ANDROID,
    ): String {
        if (useRawConfig) {
            // 关闭时根本不会进这里。打开后仍拒绝 insecure，其余字段按用户原文。
            return RawConfig.accept(rawConfig) ?: throw IllegalArgumentException("原始配置不是合法 JSON，或把 insecure 设成了 true")
        }
        require(nodes.isNotEmpty()) { "没有节点，不能生成配置" }
        val detours = ChainPlan.detourByTag(nodes, chain)
        val exitTag = ChainPlan.exitId(chain, nodes)?.let { id -> nodes.firstOrNull { it.id == id }?.tag }
        val hasProxyOutbound = nodes.any { it.protocol != Protocols.WIREGUARD }
        val selected = nodes.firstOrNull { it.id == selectedNodeId }?.tag
        val emittedGroups = groups.mapNotNull { group ->
            groupOutbound(group, nodes, probeInterval, settings.urlTestUrl)?.let { group to it }
        }
        val activeGroup = emittedGroups.firstOrNull { (group, _) -> group.id == activeGroupId }?.first
        val defaultTag = when {
            exitTag != null -> exitTag
            activeGroup != null -> activeGroup.tag
            (autoSelect || selected == null) && hasProxyOutbound -> "auto"
            selected != null -> selected
            else -> nodes.first().tag
        }
        val split = splitDnsActive(settings, ruleSets)
        val resolverTag = if (split) "doh-cn" else "doh-bootstrap"
        // 全局模式仍保留拦截。直连和按规则集分流会把流量送出 proxy，所以这时拿掉。
        val acceptedRules = customRules.filter { CustomRoutes.ruleOk(it) }
        val routedRules = if (settings.globalMode) acceptedRules.filter { it.outbound == "block" } else acceptedRules
        val routedSets = if (settings.globalMode) ruleSets.filter { it.outbound == "block" } else ruleSets
        val acceptedHosts = hosts.filter { CustomRoutes.hostOk(it) }
        val needsDirect = routedSets.any { it.outbound == "direct" } || split || routedRules.any { it.outbound == "direct" }
        val root = buildJsonObject {
            put("log", buildJsonObject {
                // warn 而不是 debug：核心的 debug 日志会带上拨号目标，没有排障开关之前不打开。
                put("level", "warn")
                put("timestamp", true)
            })
            put("dns", dns(settings, split, resolverTag, acceptedHosts))
            put("inbounds", buildJsonArray {
                // Windows 仍由桌面端自己决定要不要 TUN。Android 关掉 tunEnabled 时不写 tun 入站。
                val proxyOnly = platform == ConfigPlatform.ANDROID && !settings.tunEnabled
                if (!proxyOnly) add(tunInbound(platform, settings.tunMtu))
                if (proxyOnly) {
                    // 仅本地代理：默认只听回环。用户明确打开局域网共享后才绑 0.0.0.0。
                    add(proxyOnlyInbound(settings.shareLan))
                } else if (settings.shareLan) {
                    add(lanInbound(settings.shareLanPort))
                } else if (FetchPolicy.wantsLocalProxy(settings.subscriptionFetchMode)) {
                    // 订阅走代理时，本机要有一个只听回环的 mixed。不绑 0.0.0.0，局域网基线不变。
                    add(loopbackInbound(settings.shareLanPort))
                }
            })
            put("outbounds", outbounds(nodes, emittedGroups, defaultTag, needsDirect, detours, settings, probeInterval))
            val endpointList = endpoints(nodes, detours)
            if (endpointList.isNotEmpty()) put("endpoints", endpointList)
            // 分流 DNS 仍要 geosite-cn 的定义。全局模式只是不把它写成路由规则。
            put("route", route(routedSets, if (split) ruleSets else routedSets, settings.blockQuic, routedRules, resolverTag))
            if (ruleSets.any { it.localPath == null }) {
                // 没有远程规则集时不落 cache.db。有 .srs 时才记住下载结果，避免每次启动都重新拉。
                // 不把 DNS 和 FakeIP 写进这个文件：那是访问历史，不该留在磁盘上。
                put("experimental", buildJsonObject {
                    put("cache_file", buildJsonObject {
                        put("enabled", true)
                        put("path", "cache.db")
                        put("store_fakeip", false)
                        put("store_dns", false)
                    })
                })
            }
        }
        return root.toString()
    }

    private fun lanInbound(port: Int): JsonObject = buildJsonObject {
        val safePort = port.takeIf { it in 1024..65535 } ?: 10808
        put("type", "mixed")
        put("tag", "mixed-in")
        // 只在用户打开共享后监听所有网卡。默认配置里没有这一段。
        put("listen", "0.0.0.0")
        put("listen_port", safePort)
    }

    private fun proxyOnlyInbound(shareLan: Boolean): JsonObject = buildJsonObject {
        put("type", "mixed")
        put("tag", "mixed-proxy")
        // 7890 只给仅本地代理模式。没开共享时地址出不了这台设备。
        put("listen", if (shareLan) "0.0.0.0" else "127.0.0.1")
        put("listen_port", FetchPolicy.PROXY_ONLY_PORT)
    }

    private fun loopbackInbound(port: Int): JsonObject = buildJsonObject {
        val safePort = port.takeIf { it in 1024..65535 } ?: 10808
        put("type", "mixed")
        put("tag", "mixed-local")
        // 只给本机订阅回退用。回环地址出不了这台设备。
        put("listen", "127.0.0.1")
        put("listen_port", safePort)
    }

    private fun tunInbound(platform: ConfigPlatform, mtu: Int): JsonObject = buildJsonObject {
        put("type", "tun")
        put("tag", "tun-in")
        if (platform == ConfigPlatform.WINDOWS) {
            // Windows 上接口名要稳定，断开后系统路由才能对上同一块 WinTUN 网卡。
            put("interface_name", "Hangxian")
        }
        put("address", buildJsonArray {
            add("172.19.0.1/30")
            // 接口上必须有 IPv6 地址，系统才会安装 ::/0。只有 IPv4 时，IPv6 会从物理网卡漏出去。
            add("fdfe:dcba:9876::1/126")
        })
        // 较大的 TUN MTU 减少用户态读写次数；弱网或特定 OEM 内核可下调至 1400/1500。
        put("mtu", mtu.coerceIn(1280, 9000))
        put("auto_route", true)
        // 没被隧道接住的流量直接失败，而不是绕回物理网卡。Windows 上 strict_route 还会写防火墙规则。
        put("strict_route", true)
        // mixed：TCP 走系统栈（快），UDP 走 gVisor（兼容）。这是 Android 上官方客户端的同一选择。
        put("stack", "mixed")
        put("dns_mode", "hijack")
        put("dns_address", buildJsonArray {
            add("172.19.0.2")
            add("fdfe:dcba:9876::2")
        })
        put("endpoint_independent_nat", true)
    }

    private fun splitDnsActive(settings: UserSettings, ruleSets: List<BinaryRuleSet>): Boolean {
        if (!settings.splitDns) return false
        if (!domesticDohAllowed(settings.domesticDohIp, settings.domesticDohName)) return false
        // 规则必须在本地。没有 geosite-cn 就无法把两边的查询分开，这时保持原来的境外 DoH。
        return ruleSets.any { it.tag == "geosite-cn" && it.localPath != null }
    }

    private fun domesticDohAllowed(ip: String, name: String): Boolean {
        val bare = ip.trim().removePrefix("[").removeSuffix("]")
        val isIp = bare.matches(Regex("^[0-9.]+$")) ||
            (bare.contains(':') && runCatching {
                java.net.InetAddress.getByName(bare) is java.net.Inet6Address
            }.getOrDefault(false))
        if (!isIp) return false
        if (name.any { it.isWhitespace() || it == '/' || it == '@' }) return false
        return name.isNotBlank() && !name.contains("://")
    }

    private fun dns(settings: UserSettings, split: Boolean, resolverTag: String, hosts: List<HostOverride>): JsonObject = buildJsonObject {
        val primary = DnsUpstream.parse(DnsUpstream.normalize(settings.dnsUpstream))!!
        val racePeer = racePeer(settings, primary)
        put("servers", buildJsonArray {
            add(encryptedDns("doh-cloudflare", primary, "proxy", resolverTag))
            if (racePeer != null) {
                add(encryptedDns("doh-quad9", racePeer, "proxy", resolverTag))
            }
            if (split) {
                // 国内解析只经 direct。查询先在本地按规则集分类，国内解析器看不到其余域名。
                add(doh("doh-cn", settings.domesticDohIp, settings.domesticDohName, "direct"))
            } else {
                // 引导解析器：不设 detour（默认直连，不依赖 direct 出站），仅用于解析节点域名与自定义 DoH 主机。
                add(doh("doh-bootstrap", "223.5.5.5", "dns.alidns.com", null))
            }
            if (settings.fakeIp) {
                add(buildJsonObject {
                    put("type", "fakeip")
                    put("tag", "fakeip")
                    put("inet4_range", "198.18.0.0/15")
                    put("inet6_range", "2001:2::/48")
                })
            }
        })
        put("rules", dnsRules(settings, split, hosts, racePeer != null))
        put("final", "doh-cloudflare")
        // prefer_ipv4 仍会解析 AAAA，只是优先用 IPv4。关掉 IPv6 解析并不能代替把 ::/0 送进隧道。
        put("strategy", "prefer_ipv4")
        put("cache_capacity", CoreLimits.DNS_CACHE_CAPACITY)
        put("optimistic", buildJsonObject {
            put("enabled", true)
            put("timeout", CoreLimits.OPTIMISTIC_DNS_TIMEOUT)
        })
    }

    private fun doh(tag: String, ip: String, serverName: String, detour: String?): JsonObject = buildJsonObject {
        put("type", "https")
        put("tag", tag)
        // 用 IP 而不是域名，避免为了解析 DNS 服务器本身再发一次明文查询。
        // SNI 必须是证书上的名字，否则校验会失败；失败就该失败，不能改成 insecure。
        put("server", ip)
        put("server_port", 443)
        put("path", "/dns-query")
        detour?.let { put("detour", it) }
        put("tls", buildJsonObject {
            put("enabled", true)
            put("server_name", serverName)
            put("insecure", false)
        })
    }

    private fun encryptedDns(tag: String, upstream: DnsUpstream.Parsed, detour: String?, resolverTag: String): JsonObject = buildJsonObject {
        put("type", upstream.kind)
        put("tag", tag)
        put("server", upstream.dialHost)
        put("server_port", upstream.port)
        if (upstream.kind == "https") put("path", upstream.path)
        detour?.let { put("detour", it) }
        if (!isIpLiteral(upstream.dialHost)) {
            put("domain_resolver", resolverTag)
        }
        put("tls", buildJsonObject {
            put("enabled", true)
            put("server_name", upstream.serverName)
            put("insecure", false)
        })
    }

    /** 竞速的第二条必须和主上游不同，而且仍然是加密 DNS。 */
    private fun racePeer(settings: UserSettings, primary: DnsUpstream.Parsed): DnsUpstream.Parsed? {
        if (!settings.dnsRace) return null
        val quad9 = DnsUpstream.parse(DnsUpstream.QUAD9)!!
        val cloudflare = DnsUpstream.parse(DnsUpstream.CLOUDFLARE)!!
        return if (primary.dialHost == quad9.dialHost && primary.kind == "https") cloudflare else quad9
    }

    private fun dnsRules(settings: UserSettings, split: Boolean, hosts: List<HostOverride>, racing: Boolean): JsonArray = buildJsonArray {
        hosts.forEach { host ->
            val kind = if (host.address.contains(':')) "AAAA" else "A"
            add(buildJsonObject {
                put("domain", host.name)
                put("action", "predefined")
                put("rcode", "NOERROR")
                put("answer", buildJsonArray { add("${host.name}. IN $kind ${host.address}") })
            })
        }
        if (settings.fakeIp) {
            // A/AAAA 直接给 FakeIP，不再打到上游。其他类型（HTTPS、TXT）继续走下面的 DoH。
            add(buildJsonObject {
                put("query_type", buildJsonArray {
                    add("A")
                    add("AAAA")
                })
                put("action", "route")
                put("server", "fakeip")
            })
        }
        if (split) {
            // 放在竞速前面。匹配到的查询只问国内 DoH，不再参加境外那两条竞速。
            add(buildJsonObject {
                put("rule_set", "geosite-cn")
                put("action", "route")
                put("server", "doh-cn")
            })
        }
        if (racing) {
            // 1.14 的 race：两条 evaluate 同时发出，谁先带回可用答案，对应的 respond 就赢，另一条取消。
            // 这是并行而不是“先等第一条超时再问第二条”。两条都是加密 DNS，竞速不把查询退回明文。
            add(evaluate("doh-cloudflare", "eval-cloudflare"))
            add(evaluate("doh-quad9", "eval-quad9"))
            add(respondIf("eval-cloudflare"))
            add(respondIf("eval-quad9"))
        }
    }

    private fun evaluate(server: String, tag: String): JsonObject = buildJsonObject {
        put("action", "evaluate")
        put("server", server)
        put("tag", tag)
        put("timeout", "2s")
    }

    private fun respondIf(tag: String): JsonObject = buildJsonObject {
        put("match_response", tag)
        put("ip_accept_any", true)
        put("race", true)
        put("action", "respond")
    }

    private fun outbounds(
        nodes: List<ProxyNode>,
        emittedGroups: List<Pair<PolicyGroup, JsonObject>>,
        defaultTag: String,
        ruleSetsUsesDirect: Boolean,
        detours: Map<String, String>,
        settings: UserSettings,
        probeInterval: String,
    ): JsonArray = buildJsonArray {
        val proxies = nodes.filter { it.protocol != Protocols.WIREGUARD }
        add(buildJsonObject {
            put("type", "selector")
            put("tag", "proxy")
            put("outbounds", buildJsonArray {
                if (proxies.isNotEmpty()) add("auto")
                nodes.forEach { add(it.tag) }
                emittedGroups.forEach { (group, _) -> add(group.tag) }
            })
            put("default", defaultTag)
        })
        if (proxies.isNotEmpty()) {
            add(urltest("auto", proxies.map { it.tag }, CoreLimits.URLTEST_TOLERANCE_MS, probeInterval, settings.urlTestUrl))
        }
        emittedGroups.forEach { (_, obj) -> add(obj) }
        proxies.forEach { add(outbound(it, detours[it.tag], settings)) }
        add(buildJsonObject {
            put("type", "block")
            put("tag", "block")
        })
        // direct 只在用户明确把某条规则送到直连时才放进配置。没有这条出站，核心会拒绝启动，而不是悄悄改走别的。
        if (ruleSetsUsesDirect) {
            add(buildJsonObject {
                put("type", "direct")
                put("tag", "direct")
            })
        }
    }

    private fun urltest(tag: String, members: List<String>, tolerance: Int, interval: String, url: String): JsonObject = buildJsonObject {
        put("type", "urltest")
        put("tag", tag)
        put("outbounds", buildJsonArray { members.forEach { add(it) } })
        // 核心自己的 URLTest。tolerance 就是迟滞：新节点必须快过这个差值才切换，避免来回抖动。
        put("url", LatencyEndpoint.normalize(url))
        put("interval", interval)
        put("tolerance", tolerance)
        put("idle_timeout", "30m")
    }

    private fun groupOutbound(group: PolicyGroup, nodes: List<ProxyNode>, interval: String, url: String): JsonObject? {
        val members = group.nodeIds.mapNotNull { id -> nodes.firstOrNull { it.id == id } }
        if (members.isEmpty()) return null
        return when (group.kind) {
            PolicyGroup.URLTEST -> {
                val tags = members.filter { it.protocol != Protocols.WIREGUARD }.map { it.tag }
                if (tags.isEmpty()) null else urltest(group.tag, tags, group.toleranceMs, interval, url)
            }
            PolicyGroup.FALLBACK -> {
                // 1.14 没有 fallback 出站。用 selector 保持用户给的顺序，default 是测通的第一个。
                val active = members.firstOrNull { it.id == group.activeNodeId } ?: members.first()
                buildJsonObject {
                    put("type", "selector")
                    put("tag", group.tag)
                    put("outbounds", buildJsonArray { members.forEach { add(it.tag) } })
                    put("default", active.tag)
                }
            }
            else -> null
        }
    }

    private fun endpoints(nodes: List<ProxyNode>, detours: Map<String, String>): JsonArray = buildJsonArray {
        nodes.filter { it.protocol == Protocols.WIREGUARD }.forEach { node ->
            add(buildJsonObject {
                put("type", "wireguard")
                put("tag", node.tag)
                // 不打开 system。系统接口要 root，普通应用用用户态 WireGuard。
                put("system", false)
                put("address", buildJsonArray {
                    val addrs = (node.localAddress ?: "10.0.0.2/32")
                        .split(',')
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                    if (addrs.isEmpty()) add("10.0.0.2/32") else addrs.forEach { add(it) }
                })
                put("private_key", node.secret)
                put("peers", buildJsonArray {
                    add(buildJsonObject {
                        put("address", node.server)
                        put("port", node.port)
                        put("public_key", node.peerPublicKey.orEmpty())
                        node.preSharedKey?.let { put("pre_shared_key", it) }
                        put("allowed_ips", buildJsonArray {
                            add("0.0.0.0/0")
                            add("::/0")
                        })
                    })
                })
                detours[node.tag]?.let { put("detour", it) }
            })
        }
    }

    private fun outbound(node: ProxyNode, detour: String?, settings: UserSettings): JsonObject = buildJsonObject {
        put("type", node.protocol)
        put("tag", node.tag)
        put("server", node.server)
        put("server_port", node.port)
        detour?.let { put("detour", it) }
        when (node.protocol) {
            Protocols.SHADOWSOCKS -> {
                put("method", node.method ?: "aes-256-gcm")
                put("password", node.secret)
            }
            Protocols.TROJAN -> put("password", node.secret)
            Protocols.HYSTERIA2 -> {
                put("password", node.secret)
                val hop = node.hopPorts
                if (settings.portHop && hop != null) {
                    // 单端口仍保留。跳跃范围来自节点自己的分享链接，不替用户猜一段端口。
                    put("server_ports", buildJsonArray { add(hop) })
                }
                if (settings.hysteriaUpMbps > 0) put("up_mbps", settings.hysteriaUpMbps.coerceAtMost(10_000))
                if (settings.hysteriaDownMbps > 0) put("down_mbps", settings.hysteriaDownMbps.coerceAtMost(10_000))
                val obfs = node.obfs
                if (!obfs.isNullOrBlank()) {
                    // 混淆只在节点自己写明时带上。猜一个类型会让对端直接拒连。
                    put("obfs", buildJsonObject {
                        put("type", obfs)
                        node.obfsPassword?.let { put("password", it) }
                    })
                }
            }
            Protocols.TUIC -> {
                put("uuid", node.secret.substringBefore(':'))
                put("password", node.secret.substringAfter(':', ""))
                put("congestion_control", node.congestion ?: "bbr")
            }
            Protocols.VMESS -> {
                put("uuid", node.secret)
                put("security", node.method ?: "auto")
                put("alter_id", node.alterId)
            }
            else -> {
                put("uuid", node.secret)
                node.flow?.let { put("flow", it) }
            }
        }
        if (node.tls || node.protocol == Protocols.TROJAN || node.protocol == Protocols.HYSTERIA2 || node.protocol == Protocols.TUIC) {
            put("tls", tls(node, settings))
        }
        if (node.protocol in MUX_PROTOCOLS) {
            // 这两个拨号开关只对 TCP 有意义。QUIC 协议不写，避免核心拒绝不认识的组合。
            if (settings.tcpFastOpen) put("tcp_fast_open", true)
            if (settings.multipathTcp) put("tcp_multi_path", true)
        }
        if (settings.muxPadding && node.protocol in MUX_PROTOCOLS) {
            // 填充只在用户打开后加到 TCP 代理。Hysteria2 / TUIC 是 QUIC，多路复用字段对它们没有意义。
            put("multiplex", buildJsonObject {
                put("enabled", true)
                put("protocol", "h2mux")
                put("padding", true)
            })
        }
        transport(node)?.let { put("transport", it) }
    }

    private fun tls(node: ProxyNode, settings: UserSettings): JsonObject = buildJsonObject {
        put("enabled", true)
        // 分享链接里的 insecure=1 一律丢掉。跳过证书校验等于允许中间人读代理里的流量。
        put("insecure", false)
        val serverName = node.sni ?: if (node.network?.lowercase() in setOf("ws", "httpupgrade")) node.host else null
        serverName?.let { put("server_name", it) }
        node.alpn?.takeIf { it.isNotBlank() }?.let { alpn ->
            put("alpn", buildJsonArray {
                alpn.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { add(it) }
            })
        }
        put("curve_preferences", buildJsonArray {
            if (settings.postQuantum) add("X25519MLKEM768")
            add("X25519")
            add("P256")
        })
        val isQuic = node.protocol == Protocols.HYSTERIA2 || node.protocol == Protocols.TUIC
        val reality = node.realityPublicKey
        if (reality != null) {
            put("reality", buildJsonObject {
                put("enabled", true)
                put("public_key", reality)
                node.realityShortId?.let { put("short_id", it) }
            })
            // sing-box 1.14 强制要求 Reality 客户端开启 uTLS。
            val fingerprint = (node.clientFingerprint ?: settings.utlsFingerprint)
                .takeIf { it in Protocols.FINGERPRINTS && it != "off" } ?: "chrome"
            put("utls", buildJsonObject {
                put("enabled", true)
                put("fingerprint", fingerprint)
            })
        } else {
            // uTLS 只用于基于 TCP 的 TLS。Hysteria2 / TUIC 走 QUIC，文档写明 QUIC 上只有 ECH 有意义。
            val fingerprint = (node.clientFingerprint ?: settings.utlsFingerprint).takeIf { it in Protocols.FINGERPRINTS } ?: "chrome"
            if (fingerprint != "off" && !isQuic) {
                put("utls", buildJsonObject {
                    put("enabled", true)
                    put("fingerprint", fingerprint)
                })
            }
            if (settings.ech || node.echEnabled) {
                put("ech", buildJsonObject {
                    put("enabled", true)
                    node.echQueryServerName?.takeIf { it.isNotBlank() }?.let { put("query_server_name", it) }
                })
            }
            if (!isQuic) {
                // 分片会改变 ClientHello 的外形。默认关闭，打开后部分服务器会拒连。
                if (settings.tlsFragment || node.tlsFragment) {
                    put("fragment", true)
                    put("fragment_fallback_delay", "500ms")
                }
                if (settings.recordFragment) put("record_fragment", true)
            }
        }
    }

    private fun transport(node: ProxyNode): JsonObject? {
        val type = node.network?.trim()?.lowercase() ?: return null
        if (type.isBlank() || type == "tcp" || type == "raw") return null
        return buildJsonObject {
            put("type", type)
            when (type) {
                "ws" -> {
                    node.path?.let { put("path", it) }
                    val host = node.host ?: node.sni
                    host?.let {
                        put("headers", buildJsonObject { put("Host", it) })
                    }
                    node.maxEarlyData?.takeIf { it > 0 }?.let { ed ->
                        put("max_early_data", ed)
                        put("early_data_header_name", node.earlyDataHeaderName ?: "Sec-WebSocket-Protocol")
                    }
                }
                "grpc" -> node.path?.let { put("service_name", it) }
                "http" -> {
                    node.host?.let { put("host", buildJsonArray { add(it) }) }
                    node.path?.let { put("path", it) }
                }
                "httpupgrade" -> {
                    // 1.14 的 httpupgrade 用字符串 host，不是 http 传输那种数组。
                    node.path?.let { put("path", it) }
                    (node.host ?: node.sni)?.let { put("host", it) }
                }
            }
        }
    }

    private fun route(
        ruleSets: List<BinaryRuleSet>,
        definedSets: List<BinaryRuleSet>,
        blockQuic: Boolean,
        customRules: List<CustomRule>,
        resolverTag: String,
    ): JsonObject = buildJsonObject {
        put("rules", buildJsonArray {
            add(buildJsonObject { put("action", "sniff") })
            // 端口 53 和 dns_address 都交给核心，系统解析器看不到查询。
            add(buildJsonObject {
                put("protocol", "dns")
                put("action", "hijack-dns")
            })
            if (blockQuic) {
                // UDP 443 是 HTTP/3。拦掉之后浏览器改走 TCP，路由和 TCP 代理保持同一条路。DNS 是 53，不受影响。
                add(buildJsonObject {
                    put("network", "udp")
                    put("port", 443)
                    put("action", "route")
                    put("outbound", "block")
                })
            }
            customRules.forEach { rule ->
                add(buildJsonObject {
                    if (CustomRoutes.isIp(rule.match)) put("ip_cidr", rule.match) else put("domain", rule.match)
                    put("action", "route")
                    put("outbound", rule.outbound)
                })
            }
            ruleSets.forEach { ruleSet ->
                add(buildJsonObject {
                    put("rule_set", ruleSet.tag)
                    put("action", "route")
                    put("outbound", ruleSet.outbound)
                })
            }
        })
        if (definedSets.isNotEmpty()) {
            put("rule_set", buildJsonArray {
                definedSets.forEach { ruleSet ->
                    val path = ruleSet.localPath
                    add(buildJsonObject {
                        put("format", "binary")
                        put("tag", ruleSet.tag)
                        if (path != null) {
                            // 本地文件是应用下载并核对过 SHA-256 的那一份。核心不再自己访问远程地址。
                            put("type", "local")
                            put("path", path)
                        } else {
                            put("type", "remote")
                            put("url", ruleSet.httpsUrl)
                            put("update_interval", "24h")
                            put("download_detour", "proxy")
                        }
                    })
                }
            })
        }
        put("final", "proxy")
        // Android 上防环靠平台的 protect(fd)。override_android_vpn 会把我们自己的 VPN 当成上游，形成环路。
        put("auto_detect_interface", true)
        put("override_android_vpn", false)
        put("default_domain_resolver", resolverTag)
    }

    private fun isIpLiteral(host: String): Boolean {
        val bare = host.trim().removePrefix("[").removeSuffix("]")
        return bare.matches(Regex("^(?:\\d{1,3}\\.){3}\\d{1,3}$")) || bare.contains(':')
    }

    private val MUX_PROTOCOLS = setOf(Protocols.VLESS, Protocols.VMESS, Protocols.TROJAN, Protocols.SHADOWSOCKS)
}

/**
 * 配置 JSON 的小 LRU。键是节点 id 和安全开关的哈希，不是把整份节点列表再拼成一个大字符串。
 * 命中 O(1)。最多保留 [CoreLimits.CONFIG_CACHE_ENTRIES] 份，避免参数来回切换时无限涨。
 * 生成放在锁里，避免同一个键并发生成两份大 JSON。连接时才生成，不是热路径。
 */
class ConfigCache(
    private val maxEntries: Int = CoreLimits.CONFIG_CACHE_ENTRIES,
) {
    private val map = object : LinkedHashMap<String, String>(maxEntries, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > maxEntries
    }

    fun getOrBuild(key: String, build: () -> String): String = synchronized(map) {
        map[key]?.let { return it }
        val value = build()
        map[key] = value
        value
    }
}
