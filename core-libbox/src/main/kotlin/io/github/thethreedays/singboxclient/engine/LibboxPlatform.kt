package io.github.thethreedays.singboxclient.engine

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.system.OsConstants
import io.github.thethreedays.singboxclient.core.Cidr
import io.github.thethreedays.singboxclient.core.ConnectionOwnerIds
import io.github.thethreedays.singboxclient.core.LogRedactor
import io.github.thethreedays.singboxclient.core.PlatformBridge
import io.github.thethreedays.singboxclient.core.TunSpec
import io.nekohasekai.libbox.ConnectionOwner
import io.nekohasekai.libbox.InterfaceUpdateListener
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.NeighborUpdateListener
import io.nekohasekai.libbox.NetworkInterfaceIterator
import io.nekohasekai.libbox.Notification
import io.nekohasekai.libbox.PlatformInterface
import io.nekohasekai.libbox.StringIterator
import io.nekohasekai.libbox.TunOptions
import io.nekohasekai.libbox.WIFIState
import java.net.InetSocketAddress
import java.net.NetworkInterface
import io.nekohasekai.libbox.NetworkInterface as LibboxNetworkInterface

/**
 * libbox 的平台回调，行为对齐官方 Android 客户端，但默认策略更严：
 * 不按应用分流，不读 Wi-Fi 名称，不把核心通知原文推到系统栏。
 *
 * 绑定的是 sing-box v1.14.9 经 SagerNet gomobile 生成的 Java API。
 */
internal class LibboxPlatform(
    private val context: Context,
    private val bridge: PlatformBridge,
) : PlatformInterface {
    @Volatile
    private var tunName: String = ""

    private var interfaceListener: InterfaceUpdateListener? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private val activeNetworks = LinkedHashSet<Network>()

    override fun usePlatformAutoDetectInterfaceControl(): Boolean = true

    override fun autoDetectInterfaceControl(fd: Int) {
        // protect 失败就不能继续。出站套接字会再次进入 TUN，流量在隧道里打转，最后把网络卡死。
        if (!bridge.protect(fd)) error("protect 失败")
    }

    override fun openTun(options: TunOptions): Int {
        if (VpnService.prepare(context) != null) error("缺少 VPN 权限")
        val addresses = ArrayList<Cidr>()
        options.inet4Address.forEachPrefix { prefix ->
            addresses += Cidr(prefix.address(), prefix.prefix())
        }
        options.inet6Address.forEachPrefix { prefix ->
            addresses += Cidr(prefix.address(), prefix.prefix())
        }
        val routes = ArrayList<Cidr>()
        val excludes = ArrayList<Cidr>()
        if (options.autoRoute) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                options.inet4RouteAddress.forEachPrefix { prefix ->
                    routes += Cidr(prefix.address(), prefix.prefix())
                }
                options.inet6RouteAddress.forEachPrefix { prefix ->
                    routes += Cidr(prefix.address(), prefix.prefix())
                }
                options.inet4RouteExcludeAddress.forEachPrefix { prefix ->
                    excludes += Cidr(prefix.address(), prefix.prefix())
                }
                options.inet6RouteExcludeAddress.forEachPrefix { prefix ->
                    excludes += Cidr(prefix.address(), prefix.prefix())
                }
            } else {
                options.inet4RouteRange.forEachPrefix { prefix ->
                    routes += Cidr(prefix.address(), prefix.prefix())
                }
                options.inet6RouteRange.forEachPrefix { prefix ->
                    routes += Cidr(prefix.address(), prefix.prefix())
                }
            }
        }
        val dns = ArrayList<String>()
        // dnsMode 在 1.14 里是字符串。disabled 表示核心明确不要我们改系统 DNS，那种配置我们的策略层仍会补上劫持地址。
        if (options.dnsMode?.value != Libbox.DNSModeDisabled) {
            runCatching {
                options.dnsServerAddress.forEachString { server -> dns += server }
            }
        }
        // includePackage / excludePackage 故意不传给系统。按应用排除就不是全隧道。
        // HTTP 代理也不打开。它是 TUN 之外的第二条出口。
        return bridge.establish(
            TunSpec(
                mtu = options.mtu,
                addresses = addresses,
                routes = routes,
                excludeRoutes = excludes,
                dnsServers = dns,
            ),
        )
    }

    override fun findConnectionOwner(
        ipProtocol: Int,
        sourceAddress: String,
        sourcePort: Int,
        destinationAddress: String,
        destinationPort: Int,
    ): ConnectionOwner {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) error("查找连接归属需要 Android 10")
        val uid = ConnectionOwnerIds.requireUid(
            context.getSystemService(ConnectivityManager::class.java).getConnectionOwnerUid(
                ipProtocol,
                InetSocketAddress(sourceAddress, sourcePort),
                InetSocketAddress(destinationAddress, destinationPort),
            ),
        )
        val packages = context.packageManager.getPackagesForUid(uid)?.toList().orEmpty()
        return ConnectionOwner().apply {
            userId = uid
            userName = packages.firstOrNull().orEmpty()
            processPath = ""
            setAndroidPackageNames(stringIteratorOf(packages))
        }
    }

    override fun startDefaultInterfaceMonitor(listener: InterfaceUpdateListener?) {
        interfaceListener = listener
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                synchronized(activeNetworks) { activeNetworks += network }
                val caps = connectivity.getNetworkCapabilities(network)
                val expensive = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == false
                publish(network, expensive = expensive)
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                val expensive = !networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                publish(network, expensive)
            }

            override fun onLost(network: Network) {
                val fallback = synchronized(activeNetworks) {
                    activeNetworks.remove(network)
                    activeNetworks.lastOrNull()
                }
                if (fallback != null) {
                    val caps = connectivity.getNetworkCapabilities(fallback)
                    val expensive = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == false
                    publish(fallback, expensive = expensive)
                } else {
                    interfaceListener?.updateDefaultInterface("", -1, false, false)
                }
            }
        }
        networkCallback = callback
        val request = android.net.NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        connectivity.requestNetwork(request, callback)
    }

    override fun closeDefaultInterfaceMonitor(listener: InterfaceUpdateListener?) {
        networkCallback?.let { callback ->
            runCatching {
                context.getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(callback)
            }
        }
        networkCallback = null
        interfaceListener = null
    }

    override fun getInterfaces(): NetworkInterfaceIterator {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val byName = runCatching { NetworkInterface.getNetworkInterfaces().toList().associateBy { it.name } }
            .getOrDefault(emptyMap())
        val result = ArrayList<LibboxNetworkInterface>()
        for (network in connectivity.allNetworks) {
            val link = connectivity.getLinkProperties(network) ?: continue
            val name = link.interfaceName ?: continue
            if (name == tunName) continue
            val capabilities = connectivity.getNetworkCapabilities(network) ?: continue
            val javaInterface = byName[name]
            val type = when {
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Libbox.InterfaceTypeWIFI
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Libbox.InterfaceTypeCellular
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Libbox.InterfaceTypeEthernet
                else -> Libbox.InterfaceTypeOther
            }
            var flags = 0
            if (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                flags = flags or OsConstants.IFF_UP or OsConstants.IFF_RUNNING
            }
            if (javaInterface?.isLoopback == true) flags = flags or OsConstants.IFF_LOOPBACK
            result += LibboxNetworkInterface().apply {
                index = javaInterface?.index ?: 0
                mtu = runCatching { javaInterface?.mtu ?: 0 }.getOrDefault(0)
                this.name = name
                addresses = stringIteratorOf(
                    javaInterface?.interfaceAddresses?.mapNotNull { addr ->
                        val bare = addr.address.hostAddress?.substringBefore('%') ?: return@mapNotNull null
                        "$bare/${addr.networkPrefixLength}"
                    }.orEmpty(),
                )
                this.flags = flags
                this.type = type
                dnsServer = stringIteratorOf(link.dnsServers.mapNotNull { it.hostAddress?.substringBefore('%') })
                gateway = stringIteratorOf(link.routes.mapNotNull { it.gateway?.hostAddress?.substringBefore('%') })
                metered = !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            }
        }
        return networkInterfaceIteratorOf(result)
    }

    override fun underNetworkExtension(): Boolean = false

    override fun underAppStore(): Boolean = false

    override fun includeAllNetworks(): Boolean = false

    override fun clearDNSCache() = Unit

    override fun readWIFIState(): WIFIState {
        // 不读 SSID。那需要定位权限，而且和转发流量无关。空状态让核心跳过依赖 Wi-Fi 名的规则。
        return WIFIState("", "")
    }

    override fun localDNSTransport(): io.nekohasekai.libbox.LocalDNSTransport? {
        // 返回空，核心就不会把查询交给系统解析器。系统解析器是明文的，也绕开我们的 DoH。
        return null
    }

    override fun sendNotification(notification: Notification?) {
        bridge.onLog(LogRedactor.redact(notification?.body ?: ""))
    }

    override fun cancelNotification(identifier: String, typeID: Int) = Unit

    override fun startNeighborMonitor(listener: NeighborUpdateListener?) = Unit

    override fun closeNeighborMonitor(listener: NeighborUpdateListener?) = Unit

    override fun registerMyInterface(name: String) {
        tunName = name
    }

    override fun usePlatformShell(): Boolean = false

    override fun checkPlatformShell() {
        error("不提供 root shell")
    }

    override fun openShellSession(
        user: io.nekohasekai.libbox.PlatformUser,
        command: String,
        environ: StringIterator,
        term: String,
        rows: Int,
        cols: Int,
    ): io.nekohasekai.libbox.ShellSession {
        error("不提供 root shell")
    }

    override fun lookupUser(username: String): io.nekohasekai.libbox.PlatformUser {
        error("不提供用户查询")
    }

    override fun lookupSFTPServer(): String = error("不提供")

    override fun readSystemSSHHostKey(): String = error("不提供")

    override fun tailscaleHostname(): String = ""

    override fun usePlatformBridge(): Boolean = false

    override fun createBridge(options: io.nekohasekai.libbox.BridgeOptions): io.nekohasekai.libbox.BridgeSession {
        error("不提供网桥")
    }

    private fun publish(network: Network, expensive: Boolean) {
        val link = context.getSystemService(ConnectivityManager::class.java).getLinkProperties(network) ?: return
        val name = link.interfaceName ?: return
        if (name == tunName) return
        val index = runCatching { NetworkInterface.getByName(name)?.index ?: -1 }.getOrDefault(-1)
        interfaceListener?.updateDefaultInterface(name, index, expensive, false)
    }
}
