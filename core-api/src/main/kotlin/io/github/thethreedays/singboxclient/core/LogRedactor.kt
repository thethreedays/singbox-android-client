package io.github.thethreedays.singboxclient.core

/**
 * 日志脱敏。logcat 在旧系统上可能被同设备的其他应用读到，调试包也不能打印密钥。
 * 替换是线性扫描，时间 O(n)，n 为单条日志长度；日志有行数上限，所以不是热路径。
 */
object LogRedactor {
    private val proxyUrl = Regex("""(?i)\b(?:ss|vmess|vless|trojan|hy2|hysteria2|tuic)://\S+""")
    private val userInfo = Regex("""(?i)\b(https?://)[^/\s:]+:[^/\s@]+@""")
    private val sensitiveQuery = Regex(
        """(?i)([?&](?:token|key|password|pass|pwd|uuid|id|auth|secret)=)[^&\s]+""",
    )
    private val sensitiveJson = Regex(
        """(?i)("(?:password|pass|uuid|token|secret|auth)"\s*:\s*")[^"]*(")""",
    )

    fun redact(message: String): String {
        val withoutProxyLinks = proxyUrl.replace(message) { match ->
            match.value.substringBefore("://") + "://***"
        }
        return withoutProxyLinks
            .replace(userInfo, "$1***@")
            .replace(sensitiveQuery, "$1***")
            .replace(sensitiveJson, "$1***$2")
    }
}
