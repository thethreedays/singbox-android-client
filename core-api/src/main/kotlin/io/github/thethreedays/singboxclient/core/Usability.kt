package io.github.thethreedays.singboxclient.core

/**
 * 崩溃文本落盘前先去掉口令。导出时再走一遍，避免旧文件里还留着。
 * 替换是线性扫描，不解析堆栈结构。
 */
object CrashRedactor {
    fun redact(text: String): String {
        var current = text
        current = USERINFO.replace(current, "https://redacted@")
        current = SHARE_URI.replace(current, "redacted://")
        current = QUERY_TOKEN.replace(current) { match -> "${match.groupValues[1]}redacted" }
        current = SECRET.replace(current) { match -> "${match.groupValues[1]}=redacted" }
        current = BEARER.replace(current, "Bearer redacted")
        current = UUID.replace(current, "redacted-uuid")
        current = IPV4.replace(current, "redacted-ip")
        return current
    }

    private val USERINFO = Regex("https?://[^\\s/@:]+:[^\\s/@]+@")
    private val SHARE_URI = Regex("(?i)\\b(?:vless|vmess|trojan|ss|hysteria2|hy2|tuic|wireguard|wg)://[^\\s#]+(?:#[^\\s]*)?")
    private val QUERY_TOKEN = Regex("(?i)([?&](?:token|key|auth|pbk|sid|psk)=)[^&\\s]+")
    private val SECRET = Regex("(?i)(password|passwd|token|secret|auth_data|authorization|private_key)\\s*[:=]\\s*\\S+")
    private val BEARER = Regex("(?i)bearer\\s+[A-Za-z0-9._\\-]+")
    private val UUID = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
    private val IPV4 = Regex("\\b(?:\\d{1,3}\\.){3}\\d{1,3}\\b")
}

/** 分享进来的文本只接受已知协议。file 和 javascript 不能进导入。 */
object ShareImport {
    fun allowed(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.length > 100_000) return false
        val scheme = trimmed.substringBefore(':').lowercase()
        return scheme in SCHEMES
    }

    private val SCHEMES = setOf("https", "vless", "vmess", "trojan", "ss", "hysteria2", "hy2", "tuic", "sing-box", "clash")
}

/** 到期提醒只在本机算。不把这个判断发给面板。 */
object ExpiryReminder {
    fun message(expireAtEpochSec: Long?, nowEpochSec: Long): String? {
        val expiry = expireAtEpochSec ?: return null
        val left = expiry - nowEpochSec
        if (left < 0) return "套餐已到期"
        if (left <= 3 * 24 * 3600) {
            val days = (left / (24 * 3600)).coerceAtLeast(0)
            return "套餐将在 ${days} 天内到期"
        }
        return null
    }
}

/**
 * WebDAV 上传前先用备份密码加密。密码只参与加密，不放进 URL，也不当登录口令发出去。
 */
object WebDavPayload {
    fun urlAllowed(url: String): Boolean = SpeedMath.urlAllowed(url)

    fun ciphertext(password: CharArray, plaintext: ByteArray): ByteArray {
        return BackupCrypto.encrypt(password.copyOf(), plaintext)
    }
}
