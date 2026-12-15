package io.github.thethreedays.singboxclient.core

/**
 * 日志脱敏。logcat、分享出去的文本、界面上的日志都走这里，调用方不用记得再洗一遍。
 *
 * 扫描是线性的，时间 O(n + s·n)，n 是这一行的长度，s 是额外密文的条数。
 * s 来自当前配置里的主机名、订阅地址和密钥，通常远小于 n。日志环有上限，所以这不是热路径。
 * 额外密文按长度从长到短替换，避免先换掉短的一段，把更长的令牌拆成还认得出来的两截。
 */
object LogRedactor {
    private val proxyUrl = Regex("""(?i)\b(?:ss|vmess|vless|trojan|hy2|hysteria2|tuic)://\S+""")
    private val httpsUrl = Regex("""(?i)\bhttps://[^\s]+""")
    private val uuid = Regex(
        """(?i)\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\b""",
    )
    private val ipv4 = Regex("""\b(?:\d{1,3}\.){3}\d{1,3}\b""")
    private val ipv6 = Regex("""(?i)(?<![0-9a-f:])(?:[0-9a-f]{0,4}:){2,7}[0-9a-f]{0,4}(?![0-9a-f:])""")
    private val sensitiveQuery = Regex(
        """(?i)([?&](?:token|key|password|pass|pwd|uuid|id|auth|secret)=)[^&\s]+""",
    )
    private val sensitiveJson = Regex(
        """(?i)("(?:password|pass|uuid|token|secret|auth|auth_data|email)"\s*:\s*")[^"]*(")""",
    )

    fun redact(message: String, secrets: Iterable<String> = emptyList()): String {
        var text = message
        val literals = secrets
            .map { it.trim() }
            .filter { it.length >= 6 }
            .distinct()
            .sortedByDescending { it.length }
        for (secret in literals) {
            text = text.replace(secret, "***")
        }
        text = proxyUrl.replace(text) { match ->
            match.value.substringBefore("://") + "://***"
        }
        text = httpsUrl.replace(text) { match -> redactHttps(match.value) }
        return text
            .replace(uuid, "***")
            .replace(ipv6, "***")
            .replace(ipv4, "***")
            .replace(sensitiveQuery, "$1***")
            .replace(sensitiveJson, "$1***$2")
    }

    /**
     * 订阅地址的路径和查询里经常是令牌。主机名留下，是为了出问题时还知道连的是哪一台，
     * 但用户信息、路径和查询一律抹掉。
     */
    private fun redactHttps(url: String): String {
        val schemeEnd = url.indexOf("://")
        if (schemeEnd < 0) return "https://***"
        val rest = url.substring(schemeEnd + 3)
        val host = rest.substringBefore('/').substringBefore('?').substringBefore('#')
        val hostOnly = host.substringAfter('@')
        return if ('@' in host) "https://***@$hostOnly/***" else "https://$hostOnly/***"
    }
}
