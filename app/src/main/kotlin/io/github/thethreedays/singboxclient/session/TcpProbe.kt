package io.github.thethreedays.singboxclient.session

import io.github.thethreedays.singboxclient.core.CoreLimits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket

/**
 * 核心还没跑起来时的延迟探测：只做 TCP 握手，不算协议握手。
 * 取消时关掉套接字，否则 connect 会一直占着线程直到系统超时。
 * 调用方用信号量把并发限制在常数，所以这里最多同时存在那么多个阻塞线程。
 */
suspend fun tcpRttMillis(host: String, port: Int): Long = withContext(Dispatchers.IO) {
    val socket = Socket()
    try {
        coroutineContext.job.invokeOnCompletion { runCatching { socket.close() } }
        val started = System.nanoTime()
        socket.connect(InetSocketAddress(host, port), CoreLimits.LATENCY_TIMEOUT_MS)
        (System.nanoTime() - started) / 1_000_000
    } finally {
        runCatching { socket.close() }
    }
}
