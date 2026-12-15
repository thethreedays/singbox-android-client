package io.github.thethreedays.singboxclient.core

/**
 * 按天、按节点累计流量。第一次见到某条连接只记基线，不把已经走过的字节再算一遍。
 * 计数器变小视为重连，只加上新的值。空间按天封顶，超过保留天数的桶直接丢掉，所以是 O(天数 × 节点)。
 */
object TrafficLedger {
    const val KEEP_DAYS = 90
    const val NODE_CAP = 64

    data class Counter(val up: Long = 0, val down: Long = 0) {
        operator fun plus(other: Counter) = Counter(up + other.up, down + other.down)
    }

    fun diff(previous: Map<String, Counter>, current: Map<String, Counter>): Map<String, Counter> {
        if (previous.isEmpty()) return emptyMap()
        val delta = LinkedHashMap<String, Counter>()
        for ((key, now) in current) {
            val before = previous[key] ?: continue
            val up = if (now.up >= before.up) now.up - before.up else now.up
            val down = if (now.down >= before.down) now.down - before.down else now.down
            if (up > 0 || down > 0) delta[key] = Counter(up, down)
        }
        return delta
    }

    fun add(
        history: Map<Long, Map<String, Counter>>,
        day: Long,
        delta: Map<String, Counter>,
        keepDays: Int = KEEP_DAYS,
    ): Map<Long, Map<String, Counter>> {
        if (delta.isEmpty()) return prune(history, day, keepDays)
        val next = LinkedHashMap<Long, Map<String, Counter>>(history.size + 1)
        next.putAll(history)
        val dayMap = LinkedHashMap(next[day].orEmpty())
        for ((node, amount) in delta) {
            if (node.isBlank()) continue
            dayMap[node] = (dayMap[node] ?: Counter()) + amount
        }
        next[day] = compact(dayMap)
        return prune(next, day, keepDays)
    }

    private fun compact(day: Map<String, Counter>): Map<String, Counter> {
        if (day.size <= NODE_CAP) return day
        val ranked = day.entries.sortedByDescending { it.value.up + it.value.down }
        val kept = LinkedHashMap<String, Counter>()
        var overflow = Counter()
        ranked.forEachIndexed { index, entry ->
            if (index < NODE_CAP - 1) kept[entry.key] = entry.value else overflow += entry.value
        }
        if (overflow.up > 0 || overflow.down > 0) kept["other"] = (kept["other"] ?: Counter()) + overflow
        return kept
    }

    private fun prune(history: Map<Long, Map<String, Counter>>, day: Long, keepDays: Int): Map<Long, Map<String, Counter>> {
        val oldest = day - keepDays + 1
        return history.filterKeys { it >= oldest }
    }
}
