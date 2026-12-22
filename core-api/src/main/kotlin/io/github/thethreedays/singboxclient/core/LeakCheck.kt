package io.github.thethreedays.singboxclient.core

/**
 * 泄漏自检的纯判断。网络请求在界面层做，这里只解析结果，方便单测，也不把地址写进日志。
 *
 * 默认端点选 Cloudflare：出口 IP 用 `https://1.1.1.1/cdn-cgi/trace`，STUN 用 `stun.cloudflare.com`。
 * 发出去的只有一次 GET（没有 Cookie、没有账号）和一条没有用户名的 STUN Binding。
 * 对方能看到的是隧道出口的 IP，不是节点密码。
 */
object LeakCheck {
    const val DEFAULT_EXIT_URL = "https://1.1.1.1/cdn-cgi/trace"
    const val DEFAULT_STUN_HOST = "stun.cloudflare.com"
    const val DEFAULT_STUN_PORT = 3478
    val TUNNEL_DNS = setOf("172.19.0.2", "fdfe:dcba:9876::2")

    enum class Level { OK, WARN, LEAK }

    data class Finding(val level: Level, val summary: String)

    fun exitUrlAllowed(url: String): Boolean {
        val trimmed = url.trim()
        if (!trimmed.startsWith("https://")) return false
        if (trimmed.contains('@')) return false
        val host = trimmed.substringAfter("://").substringBefore('/').substringBefore('?')
        return host.isNotEmpty() && !host.equals("localhost", true) && host != "127.0.0.1"
    }

    fun parseTraceIp(body: String): String? {
        for (line in body.lineSequence()) {
            if (line.startsWith("ip=")) {
                val ip = line.substringAfter("ip=").trim()
                if (ip.isNotEmpty() && ip.length <= 64 && !ip.contains(' ')) return ip
            }
        }
        return null
    }

    /** Cloudflare trace 的 loc 是国家代码。只在用户点了查询之后才解析，不拿来做自动归属。 */
    fun parseTraceLoc(body: String): String? {
        for (line in body.lineSequence()) {
            if (line.startsWith("loc=")) {
                val loc = line.substringAfter("loc=").trim()
                if (loc.length in 2..8 && loc.all { it.isLetter() }) return loc.uppercase()
            }
        }
        return null
    }

    /** VPN 起来之后，系统交给我们的 DNS 应该只是隧道里的劫持地址。别的地址说明查询可能没进隧道。 */
    fun dnsFinding(servers: List<String>): Finding {
        if (servers.isEmpty()) {
            return Finding(Level.WARN, "没有读到 VPN 网络的 DNS。系统解析器可能还在用原来的地址")
        }
        val outside = servers.map { it.trim().trim('[', ']') }.filter { it !in TUNNEL_DNS }
        return if (outside.isEmpty()) {
            Finding(Level.OK, "DNS 指向隧道内的劫持地址")
        } else {
            Finding(Level.LEAK, "DNS 里有隧道以外的服务器")
        }
    }

    /**
     * 接口上还挂着公网 IPv6，不一定是泄漏：全隧道会安装 ::/0，地址可以留着但路由进 TUN。
     * 只有出口 IP 和本机物理网卡上的地址相同，才能说明 IPv6 绕过了隧道。
     */
    fun ipv6Finding(physicalGlobal: List<String>, exitIp: String?): Finding {
        if (exitIp != null && exitIp in physicalGlobal) {
            return Finding(Level.LEAK, "出口 IPv6 就是本机网卡上的地址")
        }
        if (physicalGlobal.isNotEmpty() && exitIp?.contains(':') != true) {
            return Finding(Level.WARN, "本机仍有公网 IPv6，这次出口是 IPv4，不能单凭地址证明已经泄漏")
        }
        if (exitIp?.contains(':') == true) {
            return Finding(Level.OK, "看到的 IPv6 出口不是本机网卡地址")
        }
        return Finding(Level.OK, "没有观察到本机公网 IPv6")
    }

    fun isGlobalIpv6(address: String): Boolean {
        val normalized = address.substringBefore('%').lowercase()
        if (!normalized.contains(':')) return false
        if (normalized == "::1") return false
        if (normalized.startsWith("fe80:")) return false
        if (normalized.startsWith("fc") || normalized.startsWith("fd")) return false
        val head = normalized.substringBefore(':')
        val value = head.toIntOrNull(16) ?: return false
        return value in 0x2000..0x3fff
    }

    fun stunFinding(exitIp: String?, mapped: String?, physical: Set<String>): Finding {
        if (mapped.isNullOrBlank()) return Finding(Level.WARN, "STUN 没有返回映射地址")
        if (mapped in physical) return Finding(Level.LEAK, "STUN 看到的是本机网卡地址，UDP 可能绕过了隧道")
        if (exitIp != null && mapped == exitIp) return Finding(Level.OK, "STUN 看到的地址和 HTTPS 出口一致")
        if (exitIp != null) return Finding(Level.WARN, "STUN 和 HTTPS 出口不一致。UDP 和 TCP 可能走了不同的路")
        return Finding(Level.WARN, "只有 STUN 结果，没有 HTTPS 出口可以对照")
    }

    fun bindingRequest(transactionId: ByteArray): ByteArray {
        require(transactionId.size == 12)
        val packet = ByteArray(20)
        packet[0] = 0x00
        packet[1] = 0x01
        packet[4] = 0x21
        packet[5] = 0x12
        packet[6] = 0xA4.toByte()
        packet[7] = 0x42
        transactionId.copyInto(packet, 8)
        return packet
    }

    /** 解析 XOR-MAPPED-ADDRESS。失败返回 null，不抛给界面。 */
    fun xorMappedAddress(packet: ByteArray): String? {
        if (packet.size < 20) return null
        val type = ((packet[0].toInt() and 0xff) shl 8) or (packet[1].toInt() and 0xff)
        if (type != 0x0101) return null
        var offset = 20
        while (offset + 4 <= packet.size) {
            val attr = ((packet[offset].toInt() and 0xff) shl 8) or (packet[offset + 1].toInt() and 0xff)
            val length = ((packet[offset + 2].toInt() and 0xff) shl 8) or (packet[offset + 3].toInt() and 0xff)
            val value = offset + 4
            if (value + length > packet.size) return null
            if (attr == 0x0020 && length >= 8) {
                return decodeXor(packet, value, length)
            }
            offset = value + ((length + 3) and 3.inv())
        }
        return null
    }

    private fun decodeXor(packet: ByteArray, value: Int, length: Int): String? {
        val family = packet[value + 1].toInt() and 0xff
        val cookie = byteArrayOf(0x21, 0x12, 0xA4.toByte(), 0x42)
        if (family == 0x01 && length >= 8) {
            val octets = ByteArray(4)
            for (index in 0 until 4) {
                octets[index] = (packet[value + 4 + index].toInt() xor cookie[index].toInt()).toByte()
            }
            return octets.joinToString(".") { (it.toInt() and 0xff).toString() }
        }
        if (family == 0x02 && length >= 20) {
            val raw = ByteArray(16)
            for (index in 0 until 16) {
                val mask = if (index < 4) cookie[index].toInt() else packet[8 + (index - 4)].toInt()
                raw[index] = (packet[value + 4 + index].toInt() xor mask).toByte()
            }
            return formatIpv6(raw)
        }
        return null
    }

    private fun formatIpv6(raw: ByteArray): String {
        val parts = Array(8) { index ->
            val high = raw[index * 2].toInt() and 0xff
            val low = raw[index * 2 + 1].toInt() and 0xff
            (high shl 8 or low).toString(16)
        }
        return parts.joinToString(":")
    }
}
