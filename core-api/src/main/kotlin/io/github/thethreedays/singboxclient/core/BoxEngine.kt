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
    /** true 表示可以订阅读状态和连接事件。没有 AAR 时界面显示空面板，而不是假数据。 */
    val traffic: Boolean = false,
)

/** 最近一个采样间隔里的速度，加上连接以来的累计字节。采样间隔见 [CoreLimits.TRAFFIC_INTERVAL_NS]。 */
data class TrafficSample(
    val upBytesPerSec: Long = 0,
    val downBytesPerSec: Long = 0,
    val upTotal: Long = 0,
    val downTotal: Long = 0,
)

/**
 * 一条活动连接。目的地址只在连接面板里给用户判断要关哪一条，
 * 不进日志、通知、磁贴或小组件。
 */
data class LiveConnection(
    val id: String,
    val outbound: String,
    val network: String,
    val destination: String,
    val upTotal: Long = 0,
    val downTotal: Long = 0,
    /** 核心给出的命中规则。没有规则时为空，界面不编造一条。 */
    val rule: String = "",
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
    val traffic: StateFlow<TrafficSample>
    val connections: StateFlow<List<LiveConnection>>

    suspend fun start(configJson: String)

    suspend fun reload(configJson: String)

    suspend fun stop()

    /**
     * @return false 表示这次没有交给核心（未连接或未链入），调用方应改用 TCP 探测。
     */
    suspend fun urlTest(outboundTag: String): Boolean

    /** @return false 表示当前没有命令通道，界面应提示而不是假装已经断开。 */
    suspend fun closeConnection(id: String): Boolean

    /**
     * 在已启动的 selector 上切换出站。false 表示这次没交给核心，
     * 调用方应改写配置并重连，避免界面选中的节点和实际流量不一致。
     */
    suspend fun selectOutbound(group: String, outbound: String): Boolean = false
}

/** 系统查不到连接归属时返回 [INVALID_UID]。把它当成合法 uid 会把流量记到错误的应用上。 */
object ConnectionOwnerIds {
    const val INVALID_UID = -1

    fun requireUid(uid: Int): Int {
        if (uid < 0) error("找不到连接归属")
        return uid
    }
}

interface EngineHost {
    val capabilities: EngineCapabilities

    fun create(bridge: PlatformBridge): BoxEngine
}

class LibboxMissingException : IllegalStateException(
    "尚未链入 libbox（sing-box ${SingBoxPin.VERSION}）。请按文档构建 AAR 后再连接。",
)
