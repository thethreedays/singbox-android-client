package io.github.thethreedays.singboxclient.core

/**
 * 指数加权移动平均。延迟展示用它，而不是用最近一次采样：
 * 一次丢包或一次偶发快握手不该把节点排名掀翻。
 * 更新 O(1) 时间、O(1) 额外空间。
 */
object Ewma {
    fun next(previous: Double?, sample: Double, alpha: Double = CoreLimits.EWMA_ALPHA): Double {
        require(alpha in 0.0..1.0)
        if (previous == null || previous.isNaN()) return sample
        return alpha * sample + (1.0 - alpha) * previous
    }
}
