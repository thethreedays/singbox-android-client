package io.github.thethreedays.singboxclient.subscription

/**
 * 订阅响应头 Subscription-Userinfo。字段都是可选的，缺了就不画进度条。
 * 不把原文写进日志，里面可能带套餐数字。
 */
data class SubscriptionUsage(
    val uploadBytes: Long = 0,
    val downloadBytes: Long = 0,
    val totalBytes: Long = 0,
    val expireEpochSec: Long? = null,
) {
    val usedBytes: Long get() = uploadBytes + downloadBytes
}

object SubscriptionUserinfo {
    fun parse(header: String?): SubscriptionUsage? {
        if (header.isNullOrBlank()) return null
        val fields = header.split(';').mapNotNull { part ->
            val key = part.substringBefore('=', "").trim().lowercase()
            val value = part.substringAfter('=', "").trim().toLongOrNull() ?: return@mapNotNull null
            if (key.isEmpty() || value < 0) null else key to value
        }.toMap()
        if (fields.isEmpty()) return null
        return SubscriptionUsage(
            uploadBytes = fields["upload"] ?: 0,
            downloadBytes = fields["download"] ?: 0,
            totalBytes = fields["total"] ?: 0,
            expireEpochSec = fields["expire"]?.takeIf { it > 0 },
        )
    }

    fun remainingDays(expireEpochSec: Long?, nowEpochSec: Long): Long? {
        if (expireEpochSec == null || expireEpochSec <= 0) return null
        return ((expireEpochSec - nowEpochSec) / 86_400).coerceAtLeast(0)
    }
}
