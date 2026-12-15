package io.github.thethreedays.singboxclient.subscription

/**
 * 后台刷新失败时留下旧快照。不在这里解析正文：解析失败和网络失败对用户是同一件事，节点列表不动。
 * 时间 O(1)，只决定要不要替换引用。
 */
object RefreshPolicy {
    fun <T> keepOnFailure(current: T, fetched: Result<T>): T = fetched.getOrElse { current }

    fun subscriptionsDue(hours: Int): Boolean = hours > 0

    fun ruleSetDue(updatedAtEpochMs: Long, intervalHours: Int, nowEpochMs: Long): Boolean {
        if (intervalHours <= 0) return false
        if (updatedAtEpochMs <= 0L) return true
        val intervalMs = intervalHours.toLong() * 60L * 60L * 1000L
        return nowEpochMs - updatedAtEpochMs >= intervalMs
    }
}
