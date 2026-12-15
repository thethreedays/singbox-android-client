package io.github.thethreedays.singboxclient.engine

import android.content.Context
import io.github.thethreedays.singboxclient.core.BoxEngine
import io.github.thethreedays.singboxclient.core.CoreLimits
import io.github.thethreedays.singboxclient.core.EngineCapabilities
import io.github.thethreedays.singboxclient.core.EngineState
import io.github.thethreedays.singboxclient.core.EngineStatus
import io.github.thethreedays.singboxclient.core.LogRedactor
import io.github.thethreedays.singboxclient.core.PlatformBridge
import io.github.thethreedays.singboxclient.core.UrlTestResult
import io.nekohasekai.libbox.CommandClient
import io.nekohasekai.libbox.CommandClientHandler
import io.nekohasekai.libbox.CommandClientOptions
import io.nekohasekai.libbox.CommandGroup
import io.nekohasekai.libbox.CommandServer
import io.nekohasekai.libbox.CommandServerHandler
import io.nekohasekai.libbox.ConnectionEvents
import io.nekohasekai.libbox.LogEntry
import io.nekohasekai.libbox.OutboundGroup
import io.nekohasekai.libbox.OutboundGroupItem
import io.nekohasekai.libbox.OverrideOptions
import io.nekohasekai.libbox.SetupOptions
import io.nekohasekai.libbox.StatusMessage
import io.nekohasekai.libbox.SystemProxyStatus
import io.nekohasekai.libbox.newCommandClient
import io.nekohasekai.libbox.newCommandServer
import io.nekohasekai.libbox.setup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 官方 libbox 的薄适配。生命周期是：Setup 一次，CommandServer 拉起配置，
 * 再开一个只订阅分组的 CommandClient，用来收 URLTest 的延迟。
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

    private var commandServer: CommandServer? = null
    private var commandClient: CommandClient? = null

    override suspend fun start(configJson: String) = withContext(Dispatchers.IO) {
        states.value = EngineState(EngineStatus.Starting)
        ensureSetup()
        val server = checkNotNull(newCommandServer(this@LibboxBoxEngine, LibboxPlatform(context, bridge)))
        commandServer = server
        server.start()
        server.startOrReloadService(
            configJson,
            OverrideOptions(
                autoRedirect = false,
                includePackage = emptyList(),
                excludePackage = emptyList(),
            ),
        )
        commandClient = connectGroupClient()
        states.value = EngineState(EngineStatus.Started)
    }

    override suspend fun reload(configJson: String) = withContext(Dispatchers.IO) {
        val server = commandServer ?: return@withContext start(configJson)
        server.startOrReloadService(
            configJson,
            OverrideOptions(
                autoRedirect = false,
                includePackage = emptyList(),
                excludePackage = emptyList(),
            ),
        )
    }

    override suspend fun stop() = withContext(Dispatchers.IO) {
        states.value = EngineState(EngineStatus.Stopping)
        runCatching { commandClient?.disconnect() }
        runCatching { commandServer?.closeService() }
        runCatching { commandServer?.close() }
        commandClient = null
        commandServer = null
        states.value = EngineState(EngineStatus.Stopped)
    }

    override suspend fun urlTest(outboundTag: String): Boolean = withContext(Dispatchers.IO) {
        val client = commandClient ?: return@withContext false
        client.urlTest(outboundTag)
        true
    }

    override fun serviceStop() {
        bridge.requestStop()
    }

    override fun serviceReload() = Unit

    override fun getSystemProxyStatus(): SystemProxyStatus = SystemProxyStatus(false, false)

    override fun setSystemProxyEnabled(enabled: Boolean) = Unit

    override fun triggerNativeCrash() = Unit

    override fun writeDebugMessage(message: String) {
        bridge.onLog(LogRedactor.redact(message))
    }

    override fun connectSSHAgent(): Int = -1

    private fun connectGroupClient(): CommandClient {
        // v1.14.9 的 CommandClientOptions.commands 是未导出字段，用 addCommand 追加。
        val options = CommandClientOptions()
        options.addCommand(CommandGroup)
        options.statusInterval = 1_000_000_000L
        val client = checkNotNull(newCommandClient(GroupHandler(), options))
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

        override fun writeLogs(messageList: List<LogEntry>) {
            messageList.forEach { bridge.onLog(LogRedactor.redact(it.message)) }
        }

        override fun writeStatus(message: StatusMessage) = Unit

        override fun writeGroups(message: List<OutboundGroup>) {
            val now = System.currentTimeMillis()
            for (group in message) {
                for (item in group.items) {
                    val delay = item.urlTestDelay
                    // 0 是还没测，65535 是核心用来表示超时的哨兵，都不是可用延迟。
                    if (delay in 1..65_534) {
                        results.tryEmit(UrlTestResult(item.tag, delay, now))
                    }
                }
            }
        }

        override fun writeOutbounds(message: List<OutboundGroupItem>) = Unit

        override fun initializeClashMode(modeList: List<String>, currentMode: String) = Unit

        override fun updateClashMode(newMode: String) = Unit

        override fun writeConnectionEvents(events: ConnectionEvents?) {
            events?.close()
        }
    }

    private fun ensureSetup() {
        if (setupReady) return
        synchronized(LibboxBoxEngine::class.java) {
            if (setupReady) return
            val base = context.noBackupFilesDir
            val working = File(base, "libbox-work").apply { mkdirs() }
            val temp = File(base, "libbox-tmp").apply { mkdirs() }
            setup(
                SetupOptions(
                    basePath = base.absolutePath,
                    workingPath = working.absolutePath,
                    tempPath = temp.absolutePath,
                    // Go 在部分 Android 机型上有栈登记问题，官方要求打开这个补丁，否则核心会随机崩。
                    fixAndroidStack = true,
                    commandServerListenPort = 0,
                    commandServerSecret = "",
                    logMaxLines = CoreLimits.LOG_MAX_LINES,
                    // 调试包也不打开核心 debug。那一级别会把拨号目标写进崩溃日志文件。
                    debug = false,
                    crashReportSource = "hangxian",
                    appVersion = "1",
                    appMarketingVersion = "0.1.0",
                    oomKillerEnabled = true,
                    oomKillerDisabled = false,
                    oomMemoryLimit = CoreLimits.OOM_LIMIT_BYTES,
                    powerReportEnabled = false,
                    // 不写厂商和型号。平台元数据不是转发所必需的，少一份设备指纹。
                    platformMetadata = """{"os":"android"}""",
                ),
            )
            setupReady = true
        }
    }

    private companion object {
        @Volatile
        var setupReady: Boolean = false
    }
}
