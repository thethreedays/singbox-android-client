package io.github.thethreedays.singboxclient.core

import kotlin.math.ln

/**
 * 自动选择的综合代价。越低越好。
 * 延迟是主项。丢包按比例把延迟放大。抖动只占四分之一，避免一次抖动盖过稳定的低延迟。
 * 吞吐按相对 1 Mbps 的对数折算，每翻一倍大约抵 20ms。没有测过吞吐时这项是 0，不奖也不罚。
 * 一次计算 O(1)。选择仍走 [HysteresisSelector]，所以接近的节点不会来回跳。
 */
data class NodeSample(
    val id: String,
    val latencyMs: Double,
    val loss: Double = 0.0,
    val jitterMs: Double = 0.0,
    val downBytesPerSec: Long = 0,
)

object NodeScore {
    fun cost(sample: NodeSample): Double {
        val loss = sample.loss.coerceIn(0.0, 0.95)
        val latency = sample.latencyMs.coerceAtLeast(1.0) * (1.0 + loss)
        val jitter = sample.jitterMs.coerceAtLeast(0.0) * 0.25
        val bonus = if (sample.downBytesPerSec <= 125_000L) {
            0.0
        } else {
            20.0 * ln(sample.downBytesPerSec / 125_000.0)
        }
        return latency + jitter - bonus
    }

    fun choose(currentId: String?, samples: List<NodeSample>, tolerance: Double = 50.0): String? {
        if (samples.isEmpty()) return currentId
        val healthy = samples.filter { it.loss < 1.0 }
        val pool = if (healthy.isNotEmpty()) healthy else samples
        val costs = pool.associate { it.id to cost(it) }
        return HysteresisSelector.choose(currentId, costs, tolerance)
    }
}

/** 字节除以时间。时间或字节不是正数时记 0，避免除零和负速度。 */
object SpeedMath {
    fun bytesPerSec(bytes: Long, elapsedNanos: Long): Long {
        if (bytes <= 0 || elapsedNanos <= 0) return 0
        return bytes * 1_000_000_000L / elapsedNanos
    }

    fun urlAllowed(url: String): Boolean {
        if (!url.startsWith("https://")) return false
        if (url.contains("@") || url.contains("localhost") || url.contains("127.0.0.1")) return false
        return url.length <= 200
    }
}

/**
 * 只在 Wi-Fi 和蜂窝之间切换时重连。VPN 自己出现或消失不算，否则我们刚连上就会把自己拆掉。
 * 不读 SSID。传输类型就够判断是不是换了出口。
 */
object NetworkRecovery {
    fun switched(previous: String?, next: String?): Boolean {
        if (previous == null || next == null || previous == next) return false
        if (previous == "vpn" || next == "vpn") return false
        return previous in PHYSICAL && next in PHYSICAL
    }

    private val PHYSICAL = setOf("wifi", "cellular", "ethernet")
}
