package io.github.thethreedays.singboxclient.engine

import android.content.Context
import io.github.thethreedays.singboxclient.core.BoxEngine
import io.github.thethreedays.singboxclient.core.CoreLimits
import io.github.thethreedays.singboxclient.core.EngineCapabilities
import io.github.thethreedays.singboxclient.core.EngineState
import io.github.thethreedays.singboxclient.core.EngineStatus
import io.github.thethreedays.singboxclient.core.LiveConnection
import io.github.thethreedays.singboxclient.core.LogRedactor
import io.github.thethreedays.singboxclient.core.PlatformBridge
import io.github.thethreedays.singboxclient.core.TrafficSample
import io.github.thethreedays.singboxclient.core.UrlTestResult
import io.nekohasekai.libbox.CommandClient
import io.nekohasekai.libbox.CommandClientHandler
import io.nekohasekai.libbox.CommandClientOptions
import io.nekohasekai.libbox.CommandServer
import io.nekohasekai.libbox.CommandServerHandler
import io.nekohasekai.libbox.ConnectionEvents
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.LogIterator
import io.nekohasekai.libbox.OutboundGroupIterator
import io.nekohasekai.libbox.OutboundGroupItemIterator
import io.nekohasekai.libbox.OverrideOptions
import io.nekohasekai.libbox.SetupOptions
import io.nekohasekai.libbox.StatusMessage
import io.nekohasekai.libbox.StringIterator
import io.nekohasekai.libbox.SystemProxyStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 官方 libbox 的薄适配。生命周期是：Setup 一次，CommandServer 拉起配置，
 * 再开一个 CommandClient，收 URLTest、流量、连接和核心日志。采样间隔 1 秒。
 *
 * 命令通道用应用私有目录里的 unix socket（listenPort = 0），不监听 TCP，
 * 同设备的其他应用连不进来。
 * 内存软上限、关闭电量画像、debug 日志关闭，都在 SetupOptions 里一次定死。
 */
internal class LibboxBoxEngine(
    private val context: Context,
    private val bridge: PlatformBridge,
) : BoxEngine, CommandServerHandler {
    override val capabilities: EngineCapabilities = EngineModule.capabilities

    private val states = MutableStateFlow(EngineState(EngineStatus.Stopped))
    override val state = states.asStateFlow()

    private val results = MutableSharedFlow<UrlTestResult>(extraBufferCapacity = 64)
    override val urlTestResults = results.asSharedFlow()

    private val trafficState = MutableStateFlow(TrafficSample())
    override val traffic = trafficState.asStateFlow()

    private val connectionState = MutableStateFlow<List<LiveConnection>>(emptyList())
    override val connections = connectionState.asStateFlow()

    private val stateLock = Any()
    private val activeConnections = LinkedHashMap<String, LiveConnection>()
    @Volatile
    private var commandServer: CommandServer? = null
    @Volatile
    private var commandClient: CommandClient? = null

    override suspend fun start(configJson: String) = withContext(Dispatchers.IO) {
        states.value = EngineState(EngineStatus.Starting)
        try {
            ensureSetup()
            val server = checkNotNull(Libbox.newCommandServer(this@LibboxBoxEngine, LibboxPlatform(context, bridge)))
            synchronized(stateLock) { commandServer = server }
            server.start()
            server.startOrReloadService(configJson, emptyOverrideOptions())
            val client = connectGroupClient()
            synchronized(stateLock) { commandClient = client }
            states.value = EngineState(EngineStatus.Started)
        } catch (error: Throwable) {
            // 已经挂上 CommandServer 再失败时，不关掉会留下套接字和半启动的核心。
            runCatching { stop() }
            throw error
        }
    }

    override suspend fun reload(configJson: String) = withContext(Dispatchers.IO) {
        val server = synchronized(stateLock) { commandServer } ?: return@withContext start(configJson)
        server.startOrReloadService(configJson, emptyOverrideOptions())
    }

    override suspend fun stop() = withContext(Dispatchers.IO) {
        states.value = EngineState(EngineStatus.Stopping)
        val (client, server) = synchronized(stateLock) {
            val pair = commandClient to commandServer
            commandClient = null
            commandServer = null
            pair
        }
        runCatching { client?.disconnect() }
        runCatching { server?.closeService() }
        runCatching { server?.close() }
        synchronized(activeConnections) { activeConnections.clear() }
        connectionState.value = emptyList()
        trafficState.value = TrafficSample()
        states.value = EngineState(EngineStatus.Stopped)
    }

    override suspend fun urlTest(outboundTag: String): Boolean = withContext(Dispatchers.IO) {
        val client = commandClient ?: return@withContext false
        client.urlTest(outboundTag)
        true
    }

    override suspend fun closeConnection(id: String): Boolean = withContext(Dispatchers.IO) {
        val client = commandClient ?: return@withContext false
        if (id.isBlank()) return@withContext false
        client.closeConnection(id)
        true
    }

    override suspend fun selectOutbound(group: String, outbound: String): Boolean = withContext(Dispatchers.IO) {
        val client = commandClient ?: return@withContext false
        if (group.isBlank() || outbound.isBlank()) return@withContext false
        return@withContext try {
            client.selectOutbound(group, outbound)
            true
        } catch (_: Exception) {
            false
        }
    }

    override fun serviceStop() {
        bridge.requestStop()
    }

    override fun serviceReload() = Unit

    override fun getSystemProxyStatus(): SystemProxyStatus = SystemProxyStatus().apply {
        available = false
        enabled = false
    }

    override fun setSystemProxyEnabled(enabled: Boolean) = Unit

    override fun triggerNativeCrash() = Unit

    override fun writeDebugMessage(message: String) {
        bridge.onLog(LogRedactor.redact(message))
    }

    override fun connectSSHAgent(): Int = -1

    private fun connectGroupClient(): CommandClient {
        // v1.14.9 的 CommandClientOptions.commands 是未导出字段，用 addCommand 追加。
        val options = CommandClientOptions()
        options.addCommand(Libbox.CommandLog)
        options.addCommand(Libbox.CommandStatus)
        options.addCommand(Libbox.CommandGroup)
        options.addCommand(Libbox.CommandConnections)
        // 1 秒。状态里的 uplink/downlink 是这个间隔内的字节数，直接当成每秒速度，不再做第二次差分。
        options.statusInterval = CoreLimits.TRAFFIC_INTERVAL_NS
        val client = checkNotNull(Libbox.newCommandClient(GroupHandler(), options))
        client.connect()
        return client
    }

    private inner class GroupHandler : CommandClientHandler {
        override fun connected() = Unit

        override fun disconnected(message: String) {
            bridge.onLog(LogRedactor.redact(message))
        }

        override fun setDefaultLogLevel(level: Int) = Unit

        override fun clearLogs() = Unit

        override fun writeLogs(messageList: LogIterator?) {
            if (messageList == null) return
            while (messageList.hasNext()) {
                val entry = messageList.next() ?: continue
                bridge.onCoreLog(entry.level, entry.message)
            }
        }

        override fun writeStatus(message: StatusMessage?) {
            if (message == null || !message.trafficAvailable) {
                trafficState.value = trafficState.value.copy(upBytesPerSec = 0, downBytesPerSec = 0)
                return
            }
            trafficState.value = TrafficSample(
                upBytesPerSec = message.uplink,
                downBytesPerSec = message.downlink,
                upTotal = message.uplinkTotal,
                downTotal = message.downlinkTotal,
            )
        }

        override fun writeGroups(message: OutboundGroupIterator?) {
            if (message == null) return
            val now = System.currentTimeMillis()
            while (message.hasNext()) {
                val group = message.next() ?: continue
                val items = group.items ?: continue
                while (items.hasNext()) {
                    val item = items.next() ?: continue
                    val delay = item.urlTestDelay
                    // 0 是还没测，65535 是核心用来表示超时的哨兵，都不是可用延迟。
                    if (delay in 1..65_534) {
                        results.tryEmit(UrlTestResult(item.tag, delay, now))
                    }
                }
            }
        }

        override fun writeOutbounds(message: OutboundGroupItemIterator?) = Unit

        override fun initializeClashMode(modeList: StringIterator?, currentMode: String?) = Unit

        override fun updateClashMode(newMode: String?) = Unit

        override fun writeConnectionEvents(events: ConnectionEvents?) {
            if (events == null) return
            val snapshot = synchronized(activeConnections) {
                if (events.reset) activeConnections.clear()
                val iterator = events.iterator()
                while (iterator.hasNext()) {
                    val event = iterator.next() ?: continue
                    if (event.type.toLong() == Libbox.ConnectionEventClosed) {
                        activeConnections.remove(event.id)
                        continue
                    }
                    val connection = event.connection ?: continue
                    if (connection.closedAt != 0L) {
                        activeConnections.remove(connection.id)
                        continue
                    }
                    activeConnections[connection.id] = LiveConnection(
                        id = connection.id,
                        outbound = connection.outbound.ifBlank { connection.outboundType },
                        network = connection.network,
                        destination = connection.displayDestination(),
                        upTotal = connection.uplinkTotal,
                        downTotal = connection.downlinkTotal,
                        rule = connection.rule.orEmpty(),
                    )
                }
                // 超过上限时丢掉最早插入的。LinkedHashMap 的插入顺序就是这个上限的淘汰顺序，O(超出条数)。
                while (activeConnections.size > CoreLimits.CONNECTION_LIST_CAP) {
                    val eldest = activeConnections.entries.firstOrNull()?.key ?: break
                    activeConnections.remove(eldest)
                }
                activeConnections.values.toList()
            }
            connectionState.value = snapshot
        }
    }

    private fun ensureSetup() {
        if (setupReady) return
        synchronized(LibboxBoxEngine::class.java) {
            if (setupReady) return
            val base = context.noBackupFilesDir
            val working = File(base, "libbox-work").apply { mkdirs() }
            val temp = File(base, "libbox-tmp").apply { mkdirs() }
            Libbox.setup(
                SetupOptions().apply {
                    basePath = base.absolutePath
                    workingPath = working.absolutePath
                    tempPath = temp.absolutePath
                    // Go 在部分 Android 机型上有栈登记问题，官方要求打开这个补丁，否则核心会随机崩。
                    fixAndroidStack = true
                    commandServerListenPort = 0
                    commandServerSecret = ""
                    logMaxLines = CoreLimits.LOG_MAX_LINES.toLong()
                    // 调试包也不打开核心 debug。那一级别会把拨号目标写进崩溃日志文件。
                    debug = false
                    crashReportSource = "hangxian"
                    appVersion = "1"
                    appMarketingVersion = "0.1.0"
                    oomKillerEnabled = true
                    oomKillerDisabled = false
                    oomMemoryLimit = CoreLimits.OOM_LIMIT_BYTES
                    powerReportEnabled = false
                    // 不写厂商和型号。平台元数据不是转发所必需的，少一份设备指纹。
                    platformMetadata = """{"os":"android"}"""
                },
            )
            setupReady = true
        }
    }

    private fun emptyOverrideOptions(): OverrideOptions = OverrideOptions().apply {
        autoRedirect = false
        includePackage = stringIteratorOf(emptyList())
        excludePackage = stringIteratorOf(emptyList())
    }

    private companion object {
        @Volatile
        var setupReady: Boolean = false
    }
}
