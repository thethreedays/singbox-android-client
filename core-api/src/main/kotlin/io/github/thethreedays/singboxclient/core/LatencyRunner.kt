package io.github.thethreedays.singboxclient.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeout

data class LatencyEvent<T>(
    val item: T,
    val result: Result<Long>,
)

/**
 * 有界并发的延迟探测。
 *
 * 用信号量而不是让每个节点同时打出去：节点可以上千，无界并发会同时打开上千个套接字。
 * 并发上限是常数，等待时间大约 O(n / 并发)，在途探测的空间是 O(并发)。
 *
 * 取消会结束正在等待的工作。探测函数自己必须在取消时关闭套接字，否则阻塞的 connect
 * 要一直等到 TCP 超时才返回。
 *
 * 没有用单线程 Selector。那更省线程，但取消和错误路径难读，而探测不是逐包热路径。
 */
class LatencyRunner<T>(
    private val maxConcurrency: Int = CoreLimits.LATENCY_CONCURRENCY,
    private val timeoutMs: Long = CoreLimits.LATENCY_TIMEOUT_MS.toLong(),
) {
    fun probe(items: List<T>, block: suspend (T) -> Long): Flow<LatencyEvent<T>> = channelFlow {
        val gate = Semaphore(maxConcurrency)
        coroutineScope {
            for (item in items) {
                launch {
                    val result = try {
                        Result.success(gate.withPermit { withTimeout(timeoutMs) { block(item) } })
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Throwable) {
                        Result.failure(error)
                    }
                    send(LatencyEvent(item, result))
                }
            }
        }
    }
}

suspend fun <T> LatencyRunner<T>.probeAll(
    items: List<T>,
    block: suspend (T) -> Long,
): List<LatencyEvent<T>> = probe(items, block).toList()
