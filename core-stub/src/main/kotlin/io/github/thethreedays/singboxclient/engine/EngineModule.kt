package io.github.thethreedays.singboxclient.engine

import io.github.thethreedays.singboxclient.core.BoxEngine
import io.github.thethreedays.singboxclient.core.EngineCapabilities
import io.github.thethreedays.singboxclient.core.EngineHost
import io.github.thethreedays.singboxclient.core.EngineState
import io.github.thethreedays.singboxclient.core.EngineStatus
import io.github.thethreedays.singboxclient.core.LibboxMissingException
import io.github.thethreedays.singboxclient.core.PlatformBridge
import io.github.thethreedays.singboxclient.core.LiveConnection
import io.github.thethreedays.singboxclient.core.TrafficSample
import io.github.thethreedays.singboxclient.core.UrlTestResult
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 没有 libbox.aar 时的引擎。连接会失败并说明原因，不会建立 TUN。
 * `bind` 的参数用 Any，是为了让这个模块保持纯 JVM，不依赖 Android SDK。
 */
object EngineModule : EngineHost {
    override val capabilities = EngineCapabilities(libboxLinked = false, urlTest = false)

    @Suppress("UNUSED_PARAMETER")
    fun bind(context: Any) = Unit

    override fun create(bridge: PlatformBridge): BoxEngine = StubBoxEngine()
}

internal class StubBoxEngine : BoxEngine {
    override val capabilities = EngineModule.capabilities
    private val states = MutableStateFlow(EngineState(EngineStatus.Stopped))
    override val state = states.asStateFlow()
    override val urlTestResults = MutableSharedFlow<UrlTestResult>(extraBufferCapacity = 1).asSharedFlow()
    override val traffic = MutableStateFlow(TrafficSample())
    override val connections = MutableStateFlow(emptyList<LiveConnection>())

    override suspend fun start(configJson: String): Unit = throw LibboxMissingException()

    override suspend fun reload(configJson: String) = start(configJson)

    override suspend fun stop() {
        states.value = EngineState(EngineStatus.Stopped)
    }

    override suspend fun urlTest(outboundTag: String): Boolean = false

    override suspend fun closeConnection(id: String): Boolean = false

    override suspend fun selectOutbound(group: String, outbound: String): Boolean = false
}
