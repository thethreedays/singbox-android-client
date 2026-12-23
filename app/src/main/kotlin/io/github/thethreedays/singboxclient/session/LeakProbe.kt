package io.github.thethreedays.singboxclient.session

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import io.github.thethreedays.singboxclient.core.LeakCheck
import io.github.thethreedays.singboxclient.subscription.SubscriptionUrl
import io.github.thethreedays.singboxclient.subscription.readLimited
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.URL
import java.security.SecureRandom
import javax.net.ssl.HttpsURLConnection

/**
 * 自检只在已经连上隧道时发请求。没连上就去问出口 IP，等于把本机地址发给检测站。
 * HTTPS 不带 Cookie。STUN 只有 20 字节的 Binding，没有用户名。
 */
class LeakProbe(private val context: Context) {
    data class Report(val exit: String, val dns: LeakCheck.Finding, val ipv6: LeakCheck.Finding, val stun: LeakCheck.Finding)

    suspend fun run(exitUrl: String, stunHost: String, stunPort: Int): Report = withContext(Dispatchers.IO) {
        if (!LeakCheck.exitUrlAllowed(exitUrl)) throw IllegalArgumentException("出口地址不允许")
        SubscriptionUrl.check(exitUrl)
        val exitIp = fetchTrace(exitUrl)
        val dns = LeakCheck.dnsFinding(vpnDns())
        val physical = physicalIpv6()
        val ipv6 = LeakCheck.ipv6Finding(physical, exitIp)
        val stunFinding = try {
            val mapped = stun(stunHost, stunPort)
            LeakCheck.stunFinding(exitIp, mapped, physical.toSet())
        } catch (_: Exception) {
            LeakCheck.Finding(LeakCheck.Level.WARN, "STUN 探测超时或当前节点不支持 UDP")
        }
        Report(exit = exitIp ?: "没有读到", dns = dns, ipv6 = ipv6, stun = stunFinding)
    }

    private fun fetchTrace(url: String): String? {
        val connection = (URL(url).openConnection() as? HttpsURLConnection) ?: return null
        return try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 8_000
            connection.readTimeout = 8_000
            connection.setRequestProperty("Accept", "text/plain")
            connection.setRequestProperty("User-Agent", "Hangxian/0.1")
            if (connection.responseCode != 200) return null
            val body = connection.inputStream.use { readLimited(it, 64 * 1024) }.toString(Charsets.UTF_8)
            LeakCheck.parseTraceIp(body)
        } finally {
            connection.disconnect()
        }
    }

    private fun vpnDns(): List<String> {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return emptyList()
        val network = GuardedCall.orElse(null) {
            manager.allNetworks.firstOrNull { candidate ->
                manager.getNetworkCapabilities(candidate)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
            }
        } ?: return emptyList()
        return GuardedCall.orElse(emptyList()) {
            manager.getLinkProperties(network)?.dnsServers?.map { it.hostAddress.orEmpty() }.orEmpty()
        }
    }

    private fun physicalIpv6(): List<String> {
        val found = ArrayList<String>()
        val interfaces = NetworkInterface.getNetworkInterfaces() ?: return found
        for (iface in interfaces) {
            val name = iface.name.orEmpty()
            if (!iface.isUp || iface.isLoopback) continue
            if (name.startsWith("tun") || name.startsWith("ppp") || name.contains("ipsec")) continue
            for (address in iface.inetAddresses) {
                val text = address.hostAddress ?: continue
                if (LeakCheck.isGlobalIpv6(text)) found += text.substringBefore('%')
            }
        }
        return found
    }

    private fun stun(host: String, port: Int): String? {
        val id = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val request = LeakCheck.bindingRequest(id)
        DatagramSocket().use { socket ->
            socket.soTimeout = 4_000
            val address = InetAddress.getByName(host)
            socket.send(DatagramPacket(request, request.size, address, port))
            val buffer = ByteArray(512)
            val response = DatagramPacket(buffer, buffer.size)
            socket.receive(response)
            return LeakCheck.xorMappedAddress(buffer.copyOf(response.length))
        }
    }
}
