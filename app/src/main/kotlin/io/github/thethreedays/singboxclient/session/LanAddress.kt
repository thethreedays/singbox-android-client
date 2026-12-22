package io.github.thethreedays.singboxclient.session

import java.net.Inet4Address
import java.net.NetworkInterface

/** 只读本机网卡上的 IPv4，不读 Wi-Fi 名称。隧道地址不算局域网入口。 */
object LanAddress {
    fun ipv4(): String? {
        val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
        for (iface in interfaces) {
            val name = iface.name.orEmpty()
            if (!iface.isUp || iface.isLoopback) continue
            if (name.startsWith("tun") || name.startsWith("ppp") || name.contains("ipsec")) continue
            for (address in iface.inetAddresses) {
                if (address is Inet4Address && !address.isLoopbackAddress && !address.isLinkLocalAddress) {
                    return address.hostAddress
                }
            }
        }
        return null
    }
}
