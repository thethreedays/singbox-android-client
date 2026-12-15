package io.github.thethreedays.singboxclient.core

/**
 * 自动选择的迟滞。和 sing-box urltest 的 tolerance 同一条规则：
 * 挑战者必须比当前选择快出容差，才允许切换。否则排名会在两个接近的节点之间来回跳。
 * 一次选择扫描 O(n) 时间、O(1) 额外空间。
 */
object HysteresisSelector {
    fun choose(
        currentId: String?,
        rttMs: Map<String, Double>,
        toleranceMs: Double = CoreLimits.URLTEST_TOLERANCE_MS.toDouble(),
    ): String? {
        val best = rttMs.minByOrNull { it.value } ?: return currentId
        val current = currentId?.let { rttMs[it] } ?: return best.key
        return if (best.value + toleranceMs < current) best.key else currentId
    }
}
