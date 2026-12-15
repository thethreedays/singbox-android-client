package io.github.thethreedays.singboxclient.core

/**
 * 省电打开时少做探测和刷新。用户点的测速仍然会跑，只是并发从 8 降到 2，避免熄屏或省电时把射频打满。
 * 屏幕关着时把刷新间隔拉长一倍；系统省电模式里这一轮直接不做网络请求。
 */
object PowerPolicy {
    fun shouldRefresh(
        featureEnabled: Boolean,
        powerSaveMode: Boolean,
        screenOn: Boolean,
        intervalHours: Int,
        elapsedMs: Long,
    ): Boolean {
        if (intervalHours <= 0) return false
        val intervalMs = intervalHours * 3_600_000L
        if (!featureEnabled) return elapsedMs >= intervalMs
        if (powerSaveMode) return false
        val needed = if (screenOn) intervalMs else intervalMs * 2
        return elapsedMs >= needed
    }

    fun latencyConcurrency(featureEnabled: Boolean, powerSaveMode: Boolean): Int {
        return if (featureEnabled && powerSaveMode) 2 else CoreLimits.LATENCY_CONCURRENCY
    }

    /** 写进 sing-box urltest 的间隔。省电时拉长，减少核心自己的探测。 */
    fun urltestInterval(featureEnabled: Boolean, powerSaveMode: Boolean): String {
        return if (featureEnabled && powerSaveMode) "15m" else "3m"
    }

    fun samplePeriodMs(featureEnabled: Boolean, screenOn: Boolean): Long {
        return if (featureEnabled && !screenOn) 30_000 else 5_000
    }
}
