package io.github.thethreedays.singboxclient.desktop

import io.github.thethreedays.singboxclient.core.BoxEngine
import io.github.thethreedays.singboxclient.core.CoreLimits
import io.github.thethreedays.singboxclient.core.EngineCapabilities
import io.github.thethreedays.singboxclient.core.EngineState
import io.github.thethreedays.singboxclient.core.EngineStatus
import io.github.thethreedays.singboxclient.core.LiveConnection
import io.github.thethreedays.singboxclient.core.LogRedactor
import io.github.thethreedays.singboxclient.core.TrafficSample
import io.github.thethreedays.singboxclient.core.UrlTestResult
import io.github.thethreedays.singboxclient.subscription.WindowsConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom

/**
 * Windows 上不链 libbox。官方发行的 sing-box.exe 以子进程跑同一份 1.14 配置。
 * 控制面走只听回环的 Clash API，密钥留在内存里。
 */
class SingBoxEngine(
    private val coreFile: File?,
    private val logs: (String) -> Unit,
) : BoxEngine {
    override val capabilities = EngineCapabilities(
        libboxLinked = coreFile?.isFile == true,
        urlTest = coreFile?.isFile == true,
        traffic = coreFile?.isFile == true,
    )
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val states = MutableStateFlow(EngineState(EngineStatus.Stopped))
    override val state: StateFlow<EngineState> = states
    private val tests = MutableSharedFlow<UrlTestResult>(extraBufferCapacity = 16)
    override val urlTestResults: SharedFlow<UrlTestResult> = tests
    private val trafficState = MutableStateFlow(TrafficSample())
    override val traffic: StateFlow<TrafficSample> = trafficState
    private val connectionState = MutableStateFlow<List<LiveConnection>>(emptyList())
    override val connections: StateFlow<List<LiveConnection>> = connectionState

    private var process: Process? = null
    private var secret: String = ""
    private var poll: Job? = null
    private var lastUp = 0L
    private var lastDown = 0L
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun start(configJson: String) {
        val binary = coreFile ?: error("还没有官方 sing-box 核心。请按文档放到 core 目录。")
        stop()
        states.value = EngineState(EngineStatus.Starting)
        secret = randomSecret()
        val withApi = WindowsConfig.injectClashApi(configJson, secret)
        val work = DesktopPaths.runtimeDir()
        val configFile = File(work, "config.json")
        // 运行中的配置含节点密钥。只写当前用户目录，停掉就删。
        configFile.writeText(withApi)
        restrict(configFile)
        val builder = ProcessBuilder(binary.absolutePath, "run", "-c", configFile.absolutePath, "-D", work.absolutePath)
        builder.redirectErrorStream(true)
        val started = withContext(Dispatchers.IO) { builder.start() }
        process = started
        scope.launch {
            started.inputStream.bufferedReader().useLines { lines ->
                lines.forEach { line -> logs(LogRedactor.redact(line, emptyList())) }
            }
            if (states.value.status == EngineStatus.Started || states.value.status == EngineStatus.Starting) {
                states.value = EngineState(EngineStatus.Stopped, "核心已退出")
            }
        }
        if (!waitUntilReady()) {
            stop()
            error("核心没有起来。TUN 需要管理员权限，或核心文件与 1.14 配置不匹配。")
        }
        states.value = EngineState(EngineStatus.Started)
        startPoll()
    }

    override suspend fun reload(configJson: String) {
        start(configJson)
    }

    override suspend fun stop() {
        poll?.cancel()
        poll = null
        val running = process
        process = null
        if (running != null) {
            states.value = EngineState(EngineStatus.Stopping)
            running.destroy()
            withContext(Dispatchers.IO) {
                if (!running.waitFor(3, java.util.concurrent.TimeUnit.SECONDS)) running.destroyForcibly()
            }
        }
        File(DesktopPaths.runtimeDir(), "config.json").delete()
        trafficState.value = TrafficSample()
        connectionState.value = emptyList()
        secret = ""
        states.value = EngineState(EngineStatus.Stopped)
    }

    override suspend fun urlTest(outboundTag: String): Boolean = withContext(Dispatchers.IO) {
        val body = clash("GET", "/proxies/${encode(outboundTag)}/delay?timeout=5000&url=${encode("https://www.gstatic.com/generate_204")}")
            ?: return@withContext false
        val delay = runCatching { json.parseToJsonElement(body).jsonObject["delay"]?.jsonPrimitive?.content?.toInt() }.getOrNull()
            ?: return@withContext false
        tests.emit(UrlTestResult(outboundTag, delay, System.currentTimeMillis()))
        true
    }

    override suspend fun closeConnection(id: String): Boolean = withContext(Dispatchers.IO) {
        clash("DELETE", "/connections/${encode(id)}") != null
    }

    override suspend fun selectOutbound(group: String, outbound: String): Boolean = withContext(Dispatchers.IO) {
        clash("PUT", "/proxies/${encode(group)}", """{"name":"$outbound"}""") != null
    }

    private fun startPoll() {
        poll?.cancel()
        lastUp = 0
        lastDown = 0
        poll = scope.launch {
            while (isActive) {
                sample()
                delay(CoreLimits.TRAFFIC_INTERVAL_NS / 1_000_000L)
            }
        }
    }

    private fun sample() {
        val body = clash("GET", "/connections") ?: return
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return
        val up = root.long("uploadTotal")
        val down = root.long("downloadTotal")
        val sample = TrafficSample(
            upBytesPerSec = (up - lastUp).coerceAtLeast(0),
            downBytesPerSec = (down - lastDown).coerceAtLeast(0),
            upTotal = up,
            downTotal = down,
        )
        lastUp = up
        lastDown = down
        trafficState.value = sample
        val rows = (root["connections"] as? JsonArray).orEmpty().take(CoreLimits.CONNECTION_LIST_CAP).mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val meta = obj["metadata"] as? JsonObject
            val host = meta?.string("host").orEmpty().ifBlank { meta?.string("destinationIP").orEmpty() }
            val port = meta?.string("destinationPort").orEmpty()
            LiveConnection(
                id = obj.string("id"),
                outbound = (obj["chains"] as? JsonArray)?.firstOrNull()?.jsonPrimitive?.content.orEmpty(),
                network = meta?.string("network").orEmpty(),
                destination = if (port.isBlank()) host else "$host:$port",
                upTotal = obj.long("upload"),
                downTotal = obj.long("download"),
                rule = obj.string("rule"),
            )
        }
        connectionState.value = rows
    }

    private fun waitUntilReady(): Boolean {
        repeat(25) {
            if (process?.isAlive != true) return false
            if (clash("GET", "/version") != null) return true
            Thread.sleep(200)
        }
        return process?.isAlive == true
    }

    private fun clash(method: String, path: String, body: String? = null): String? {
        return try {
            val connection = URL("http://${WindowsConfig.CLASH_HOST}:${WindowsConfig.CLASH_PORT}$path").openConnection() as HttpURLConnection
            try {
                connection.requestMethod = method
                connection.connectTimeout = 800
                connection.readTimeout = 2_000
                connection.setRequestProperty("Authorization", "Bearer $secret")
                if (body != null) {
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.outputStream.use { it.write(body.toByteArray()) }
                }
                val code = connection.responseCode
                if (code !in 200..299) return null
                connection.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            } finally {
                connection.disconnect()
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun randomSecret(): String {
        val bytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun encode(value: String): String = java.net.URLEncoder.encode(value, Charsets.UTF_8)

    private fun JsonObject.string(key: String): String =
        (this[key] as? JsonPrimitive)?.content.orEmpty()

    private fun JsonObject.long(key: String): Long =
        (this[key] as? JsonPrimitive)?.content?.toLongOrNull() ?: 0L
}
