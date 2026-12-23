package io.github.thethreedays.singboxclient.core

/**
 * 流量图只做窗口和比例，不依赖图表库。
 * 界面拿这些数字自己画，测试也能在没有 Compose 的情况下核对。
 */
object TrafficChart {
    const val WINDOW = 30
    const val WEEK = 7

    data class SpeedPoint(val up: Long, val down: Long)

    data class DayBar(val day: Long, val up: Long, val down: Long) {
        val total: Long get() = up + down
    }

    fun push(window: List<SpeedPoint>, up: Long, down: Long, cap: Int = WINDOW): List<SpeedPoint> {
        val next = window + SpeedPoint(up.coerceAtLeast(0), down.coerceAtLeast(0))
        return if (next.size <= cap) next else next.takeLast(cap)
    }

    fun peak(window: List<SpeedPoint>): Long =
        window.maxOfOrNull { maxOf(it.up, it.down) }?.coerceAtLeast(1L) ?: 1L

    fun week(
        days: List<Pair<Long, Map<String, TrafficLedger.Counter>>>,
        today: Long,
        span: Int = WEEK,
    ): List<DayBar> {
        val byDay = days.associate { it.first to it.second }
        val start = today - span + 1
        return (start..today).map { day ->
            val amounts = byDay[day].orEmpty().values
            DayBar(day, amounts.sumOf { it.up }, amounts.sumOf { it.down })
        }
    }

    fun barFraction(value: Long, peak: Long): Float {
        if (peak <= 0L || value <= 0L) return 0f
        return (value.toFloat() / peak.toFloat()).coerceIn(0f, 1f)
    }
}
