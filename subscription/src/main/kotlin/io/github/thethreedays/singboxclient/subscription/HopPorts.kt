package io.github.thethreedays.singboxclient.subscription

/**
 * Hysteria2 的端口跳跃写成 sing-box 的 `20000:50000`。
 * 分享链接里常见的是 `20000-50000`。两端都必须是端口，而且左边不大于右边。
 * 不合法就丢掉，让节点继续用单个端口，而不是写出核心会拒绝的字段。
 */
object HopPorts {
    fun normalize(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        val parts = text.split(':', '-', limit = 2)
        if (parts.size != 2) return null
        val start = parts[0].toIntOrNull() ?: return null
        val end = parts[1].toIntOrNull() ?: return null
        if (start !in 1..65535 || end !in 1..65535 || start > end) return null
        return "$start:$end"
    }
}
