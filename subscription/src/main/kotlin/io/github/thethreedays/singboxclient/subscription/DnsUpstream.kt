package io.github.thethreedays.singboxclient.subscription

import java.net.URI

/**
 * 加密 DNS 上游。只接受 DoH 的 https:// 和 DoT 的 tls://。
 * udp://、tcp://、http:// 和裸 IP 都是明文，一律拒绝，加密 DNS 基线不变。
 */
object DnsUpstream {
    const val CLOUDFLARE = "https://1.1.1.1/dns-query"
    const val QUAD9 = "https://9.9.9.9/dns-query"
    const val ALIDNS = "https://dns.alidns.com/dns-query"
    const val DNSPOD = "https://doh.pub/dns-query"
    val PRESETS = listOf(CLOUDFLARE, QUAD9, ALIDNS, DNSPOD)

    data class Parsed(
        val kind: String,
        val host: String,
        val port: Int,
        val path: String,
        val serverName: String,
        val dialHost: String,
    )

    fun normalize(url: String?): String {
        val trimmed = url?.trim().orEmpty()
        return if (trimmed.isEmpty() || !allowed(trimmed)) CLOUDFLARE else trimmed
    }

    fun allowed(url: String): Boolean = parse(url) != null

    fun parse(url: String): Parsed? {
        val trimmed = url.trim()
        if (trimmed.length !in 8..200) return null
        if (trimmed.any { it.isWhitespace() || it == '@' }) return null
        val lower = trimmed.lowercase()
        if (lower.startsWith("udp://") || lower.startsWith("tcp://") || lower.startsWith("http://")) return null
        if (!trimmed.contains("://")) return null
        return when {
            trimmed.startsWith("https://") -> parseDoh(trimmed)
            trimmed.startsWith("tls://") -> parseDot(trimmed)
            else -> null
        }
    }

    fun isDefault(url: String?): Boolean {
        val normalized = normalize(url)
        return normalized == CLOUDFLARE || normalized == "https://cloudflare-dns.com/dns-query"
    }

    private fun parseDoh(url: String): Parsed? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        if (uri.scheme != "https" || uri.userInfo != null) return null
        val host = uri.host ?: return null
        if (!hostOk(host)) return null
        val port = if (uri.port == -1) 443 else uri.port
        if (port !in 1..65535) return null
        val path = uri.path?.takeIf { it.isNotBlank() } ?: "/dns-query"
        if (path.any { it.isWhitespace() }) return null
        val preset = presetDial(url)
        return Parsed(
            kind = "https",
            host = host,
            port = port,
            path = path,
            serverName = preset?.second ?: host,
            dialHost = preset?.first ?: host,
        )
    }

    private fun parseDot(url: String): Parsed? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        if (uri.scheme != "tls" || uri.userInfo != null) return null
        val host = uri.host ?: return null
        if (!hostOk(host)) return null
        val port = if (uri.port == -1) 853 else uri.port
        if (port !in 1..65535) return null
        return Parsed(
            kind = "tls",
            host = host,
            port = port,
            path = "",
            serverName = host,
            dialHost = host,
        )
    }

    private fun hostOk(host: String): Boolean {
        if (host.isBlank() || host.equals("localhost", ignoreCase = true)) return false
        if (host == "127.0.0.1" || host == "::1") return false
        return true
    }

    /** 预设用 IP 拨号，避免为了解析 DNS 服务器再发一次明文查询。 */
    private fun presetDial(url: String): Pair<String, String>? = when (url.trim()) {
        CLOUDFLARE, "https://cloudflare-dns.com/dns-query" -> "1.1.1.1" to "cloudflare-dns.com"
        QUAD9, "https://dns.quad9.net/dns-query" -> "9.9.9.9" to "dns.quad9.net"
        ALIDNS -> "223.5.5.5" to "dns.alidns.com"
        DNSPOD -> "119.29.29.29" to "doh.pub"
        else -> null
    }
}
