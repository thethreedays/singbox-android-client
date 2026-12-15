package io.github.thethreedays.singboxclient.subscription

import io.github.thethreedays.singboxclient.core.CoreLimits
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.security.MessageDigest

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
        ruleSets.forEach {
            add(it.tag)
            add(it.httpsUrl)
            add(it.outbound)
            add(it.localPath.orEmpty())
        }
        return digest.digest().toHex()
    }

    fun generate(
        nodes: List<ProxyNode>,
        selectedNodeId: String?,
        autoSelect: Boolean,
        settings: UserSettings,
        ruleSets: List<BinaryRuleSet> = emptyList(),
    ): String {
        require(nodes.isNotEmpty()) { "没有节点，不能生成配置" }
        val selected = nodes.firstOrNull { it.id == selectedNodeId }?.tag
        val defaultTag = if (autoSelect || selected == null) "auto" else selected
        val root = buildJsonObject {
            put("log", buildJsonObject {
                // warn 而不是 debug：核心的 debug 日志会带上拨号目标，没有排障开关之前不打开。
                put("level", "warn")
                put("timestamp", true)
            })
            put("dns", dns(settings))
            put("inbounds", buildJsonArray { add(tunInbound()) })
            put("outbounds", outbounds(nodes, defaultTag, ruleSets.any { it.outbound == "direct" }))
            put("route", route(ruleSets))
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

    private fun tunInbound(): JsonObject = buildJsonObject {
        put("type", "tun")
        put("tag", "tun-in")
        put("address", buildJsonArray {
            add("172.19.0.1/30")
            // 接口上必须有 IPv6 地址，系统才会安装 ::/0。只有 IPv4 时，IPv6 会从物理网卡漏出去。
            add("fdfe:dcba:9876::1/126")
        })
        // 较大的 TUN MTU 减少用户态读写次数。真正出网的包由核心按路径 MTU 分割。
        put("mtu", 9000)
        put("auto_route", true)
        // 没被隧道接住的流量直接失败，而不是绕回物理网卡。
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

    private fun dns(settings: UserSettings): JsonObject = buildJsonObject {
        put("servers", buildJsonArray {
            add(doh("doh-cloudflare", "1.1.1.1", "cloudflare-dns.com"))
            if (settings.dnsRace) {
                add(doh("doh-quad9", "9.9.9.9", "dns.quad9.net"))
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
        put("rules", dnsRules(settings))
        put("final", "doh-cloudflare")
        // prefer_ipv4 仍会解析 AAAA，只是优先用 IPv4。关掉 IPv6 解析并不能代替把 ::/0 送进隧道。
        put("strategy", "prefer_ipv4")
        put("cache_capacity", CoreLimits.DNS_CACHE_CAPACITY)
        put("optimistic", buildJsonObject {
            put("enabled", true)
            put("timeout", CoreLimits.OPTIMISTIC_DNS_TIMEOUT)
        })
    }

    private fun doh(tag: String, ip: String, serverName: String): JsonObject = buildJsonObject {
        put("type", "https")
        put("tag", tag)
        // 用 IP 而不是域名，避免为了解析 DNS 服务器本身再发一次明文查询。
        // SNI 必须是证书上的名字，否则校验会失败；失败就该失败，不能改成 insecure。
        put("server", ip)
        put("server_port", 443)
        put("path", "/dns-query")
        put("tls", buildJsonObject {
            put("enabled", true)
            put("server_name", serverName)
            put("insecure", false)
        })
    }

    private fun dnsRules(settings: UserSettings): JsonArray = buildJsonArray {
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
        if (settings.dnsRace) {
            // 1.14 的 race：两条 evaluate 同时发出，谁先带回可用答案，对应的 respond 就赢，另一条取消。
            // 这是并行而不是“先等第一条超时再问第二条”。两条都是 DoH，竞速不把查询退回明文。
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
        put("race", true)
        put("timeout", "2s")
    }

    private fun respondIf(tag: String): JsonObject = buildJsonObject {
        put("match_response", tag)
        put("ip_accept_any", true)
        put("race", true)
        put("action", "respond")
    }

    private fun outbounds(nodes: List<ProxyNode>, defaultTag: String, ruleSetsUsesDirect: Boolean): JsonArray = buildJsonArray {
        add(buildJsonObject {
            put("type", "selector")
            put("tag", "proxy")
            put("outbounds", buildJsonArray {
                add("auto")
                nodes.forEach { add(it.tag) }
            })
            put("default", defaultTag)
        })
        add(buildJsonObject {
            put("type", "urltest")
            put("tag", "auto")
            put("outbounds", buildJsonArray { nodes.forEach { add(it.tag) } })
            // 核心自己的 URLTest。tolerance 就是迟滞：新节点必须快过这个差值才切换，避免来回抖动。
            put("url", "https://www.gstatic.com/generate_204")
            put("interval", "3m")
            put("tolerance", CoreLimits.URLTEST_TOLERANCE_MS)
            put("idle_timeout", "30m")
        })
        nodes.forEach { add(outbound(it)) }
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

    private fun outbound(node: ProxyNode): JsonObject = buildJsonObject {
        put("type", node.protocol)
        put("tag", node.tag)
        put("server", node.server)
        put("server_port", node.port)
        when (node.protocol) {
            Protocols.SHADOWSOCKS -> {
                put("method", node.method ?: "aes-256-gcm")
                put("password", node.secret)
            }
            Protocols.TROJAN, Protocols.HYSTERIA2 -> put("password", node.secret)
            Protocols.TUIC -> {
                put("uuid", node.secret.substringBefore(':'))
                put("password", node.secret.substringAfter(':', ""))
                put("congestion_control", node.congestion ?: "bbr")
            }
            Protocols.VMESS -> {
                put("uuid", node.secret)
                put("security", node.method ?: "auto")
                put("alter_id", 0)
            }
            else -> {
                put("uuid", node.secret)
                node.flow?.let { put("flow", it) }
            }
        }
        if (node.tls || node.protocol == Protocols.TROJAN || node.protocol == Protocols.HYSTERIA2 || node.protocol == Protocols.TUIC) {
            put("tls", tls(node))
        }
        transport(node)?.let { put("transport", it) }
    }

    private fun tls(node: ProxyNode): JsonObject = buildJsonObject {
        put("enabled", true)
        // 分享链接里的 insecure=1 一律丢掉。跳过证书校验等于允许中间人读代理里的流量。
        put("insecure", false)
        node.sni?.let { put("server_name", it) }
        node.alpn?.takeIf { it.isNotBlank() }?.let { alpn ->
            put("alpn", buildJsonArray {
                alpn.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { add(it) }
            })
        }
        // uTLS 只用于基于 TCP 的 TLS。Hysteria2 / TUIC 走 QUIC，套上 uTLS 没有意义，也可能被核心拒绝。
        if (node.protocol != Protocols.HYSTERIA2 && node.protocol != Protocols.TUIC) {
            put("utls", buildJsonObject {
                put("enabled", true)
                put("fingerprint", "chrome")
            })
        }
    }

    private fun transport(node: ProxyNode): JsonObject? {
        val type = node.network ?: return null
        if (type.isBlank() || type == "tcp" || type == "raw") return null
        return buildJsonObject {
            put("type", type)
            when (type) {
                "ws" -> {
                    node.path?.let { put("path", it) }
                    node.host?.let {
                        put("headers", buildJsonObject { put("Host", it) })
                    }
                }
                "grpc" -> node.path?.let { put("service_name", it) }
                "http" -> {
                    node.host?.let { put("host", buildJsonArray { add(it) }) }
                    node.path?.let { put("path", it) }
                }
            }
        }
    }

    private fun route(ruleSets: List<BinaryRuleSet>): JsonObject = buildJsonObject {
        put("rules", buildJsonArray {
            add(buildJsonObject { put("action", "sniff") })
            // 端口 53 和 dns_address 都交给核心，系统解析器看不到查询。
            add(buildJsonObject {
                put("protocol", "dns")
                put("action", "hijack-dns")
            })
            ruleSets.forEach { ruleSet ->
                add(buildJsonObject {
                    put("rule_set", ruleSet.tag)
                    put("action", "route")
                    put("outbound", ruleSet.outbound)
                })
            }
        })
        if (ruleSets.isNotEmpty()) {
            put("rule_set", buildJsonArray {
                ruleSets.forEach { ruleSet ->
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
                        }
                    })
                }
            })
        }
        put("final", "proxy")
        // Android 上防环靠平台的 protect(fd)。override_android_vpn 会把我们自己的 VPN 当成上游，形成环路。
        put("auto_detect_interface", true)
        put("override_android_vpn", false)
    }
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
