package io.github.thethreedays.singboxclient.core

import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

enum class EngineStatus {
    Stopped,
    Starting,
    Started,
    Stopping,
}

data class EngineState(
    val status: EngineStatus,
    val message: String? = null,
)

data class EngineCapabilities(
    /** false 表示当前进程没有链入 libbox，连接会被拒绝，不会拉起黑洞 TUN。 */
    val libboxLinked: Boolean,
    /** true 表示可以调用 sing-box 自己的 URLTest，而不是只做 TCP 握手。 */
    val urlTest: Boolean,
)

data class UrlTestResult(
    val tag: String,
    val delayMs: Int,
    val testedAtEpochMs: Long,
)

/**
 * 与 libbox 无关的核心控制面。界面和隧道只依赖这个接口，
 * 这样没有 AAR 时工程仍能编译，链入 AAR 后只替换实现。
 */
interface BoxEngine {
    val capabilities: EngineCapabilities
    val state: StateFlow<EngineState>
    val urlTestResults: SharedFlow<UrlTestResult>

    suspend fun start(configJson: String)

    suspend fun reload(configJson: String)

    suspend fun stop()

    /**
     * @return false 表示这次没有交给核心（未连接或未链入），调用方应改用 TCP 探测。
     */
    suspend fun urlTest(outboundTag: String): Boolean
}

interface EngineHost {
    val capabilities: EngineCapabilities

    fun create(bridge: PlatformBridge): BoxEngine
}

class LibboxMissingException : IllegalStateException(
    "尚未链入 libbox（sing-box ${SingBoxPin.VERSION}）。请按文档构建 AAR 后再连接。",
)
