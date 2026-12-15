package io.github.thethreedays.singboxclient.tunnel

import io.github.thethreedays.singboxclient.core.BoxEngine
import io.github.thethreedays.singboxclient.core.EngineHost
import io.github.thethreedays.singboxclient.core.EngineState
import io.github.thethreedays.singboxclient.core.EngineStatus
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * 进程内的隧道状态。服务和界面在同一个进程，不把配置放进 Intent 或广播。
 * 进程被杀掉之后状态自然回到停止，这是对的：没有进程就没有隧道。
 */
object TunnelRuntime {
    @Volatile
    var host: EngineHost? = null

    val state = MutableStateFlow(EngineState(EngineStatus.Stopped))

    @Volatile
    var activeEngine: BoxEngine? = null

    /** 服务把已经脱敏的核心日志交回界面。不经过广播，广播会被别的应用听到。 */
    @Volatile
    var onLog: ((level: Int, line: String) -> Unit)? = null
}
