package io.github.thethreedays.singboxclient.core

/**
 * 全隧道的不变量。安全优先于“局域网直连”或“某个 App 绕过”：
 * 任何排除路由、任何缺了的默认路由，都会在进入系统 VPN 之前被改掉。
 */
object TunnelPolicy {
    val ipv4Default = Cidr("0.0.0.0", 0)
    val ipv6Default = Cidr("::", 0)

    /**
     * 接口上没有 IPv6 地址时，Android 可能根本不安装 ::/0。
     * 只拦 IPv4 会把 IPv6 留在物理网卡上，这是最常见的泄漏。
     */
    val fallbackIpv4 = Cidr("172.19.0.1", 30)
    val fallbackIpv6 = Cidr("fdfe:dcba:9876::1", 126)

    val hijackDnsIpv4 = "172.19.0.2"
    val hijackDnsIpv6 = "fdfe:dcba:9876::2"

    fun enforceFullTunnel(spec: TunSpec): TunSpec {
        val addresses = spec.addresses.toMutableList()
        if (addresses.none { it.address.contains(':') }) {
            addresses += fallbackIpv6
        }
        if (addresses.none { !it.address.contains(':') }) {
            addresses += fallbackIpv4
        }

        val routes = spec.routes.toMutableList()
        if (routes.none { it.address == ipv4Default.address && it.prefix == 0 }) {
            routes += ipv4Default
        }
        if (routes.none { it.address == ipv6Default.address && it.prefix == 0 }) {
            routes += ipv6Default
        }

        val dns = spec.dnsServers.toMutableList()
        if (dns.none { !it.contains(':') }) dns += hijackDnsIpv4
        if (dns.none { it.contains(':') }) dns += hijackDnsIpv6

        return spec.copy(
            addresses = addresses,
            routes = routes,
            // 排除路由是泄漏口。出站防环靠 protect(fd)，不靠在路由表上挖洞。
            excludeRoutes = emptyList(),
            dnsServers = dns,
        )
    }
}
