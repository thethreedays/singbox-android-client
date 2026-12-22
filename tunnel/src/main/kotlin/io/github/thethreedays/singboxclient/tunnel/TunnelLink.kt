package io.github.thethreedays.singboxclient.tunnel

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import io.github.thethreedays.singboxclient.core.BoxEngine
import io.github.thethreedays.singboxclient.core.EngineCapabilities
import io.github.thethreedays.singboxclient.core.EngineState
import io.github.thethreedays.singboxclient.core.EngineStatus
import io.github.thethreedays.singboxclient.core.LiveConnection
import io.github.thethreedays.singboxclient.core.TrafficSample
import io.github.thethreedays.singboxclient.core.UrlTestResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * 核心跑在 :core 进程。界面不能直接摸那个进程里的对象，所以用一条不导出的 Messenger。
 * 只传状态、速度、连接和测速结果。配置仍然从加密文件读，不放进这条消息里。
 */
object TunnelMessages {
    const val REGISTER = 1
    const val STATE = 2
    const val LOG = 3
    const val TRAFFIC = 4
    const val CONNECTIONS = 5
    const val CLOSE = 6
    const val URLTEST = 7
    const val URLTEST_RESULT = 8
    const val SELECT = 9
    const val SELECT_RESULT = 10
    const val ACTION = "io.github.thethreedays.singboxclient.action.CONTROL"

    const val STATUS = "status"
    const val DETAIL = "detail"
    const val LEVEL = "level"
    const val LINE = "line"
    const val UP_RATE = "up-rate"
    const val DOWN_RATE = "down-rate"
    const val UP = "up"
    const val DOWN = "down"
    const val REQUEST = "request"
    const val TAG = "tag"
    const val DELAY = "delay"
    const val ROWS = "rows"
    const val GROUP = "group"
    const val OUTBOUND = "outbound"
    const val OK = "ok"
}

class TunnelControlService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val clients = ArrayList<Messenger>()
    private val handler = Handler(Looper.getMainLooper()) { message ->
        when (message.what) {
            TunnelMessages.REGISTER -> {
                message.replyTo?.let { client ->
                    synchronized(clients) { if (client !in clients) clients += client }
                    send(client, stateMessage(TunnelRuntime.state.value))
                }
                true
            }
            TunnelMessages.CLOSE -> {
                val id = message.data?.getString(TunnelMessages.TAG).orEmpty()
                scope.launch { TunnelRuntime.activeEngine?.closeConnection(id) }
                true
            }
            TunnelMessages.URLTEST -> {
                val tag = message.data?.getString(TunnelMessages.TAG).orEmpty()
                val request = message.data?.getInt(TunnelMessages.REQUEST) ?: 0
                val replyTo = message.replyTo
                scope.launch {
                    val delay = probe(tag)
                    if (replyTo != null) send(replyTo, urlTestMessage(request, tag, delay))
                }
                true
            }
            TunnelMessages.SELECT -> {
                val group = message.data?.getString(TunnelMessages.GROUP).orEmpty()
                val outbound = message.data?.getString(TunnelMessages.OUTBOUND).orEmpty()
                val request = message.data?.getInt(TunnelMessages.REQUEST) ?: 0
                val replyTo = message.replyTo
                scope.launch {
                    val ok = TunnelRuntime.activeEngine?.selectOutbound(group, outbound) == true
                    if (replyTo != null) send(replyTo, selectMessage(request, ok))
                }
                true
            }
            else -> false
        }
    }
    private val messenger = Messenger(handler)
    private var watch: Job? = null

    override fun onCreate() {
        super.onCreate()
        CoreFanout.send = { message -> broadcast(message) }
        watch = scope.launch {
            launch {
                TunnelRuntime.state.collect { state ->
                    broadcast(stateMessage(state))
                    if (state.status == EngineStatus.Started) {
                        watchEngine()
                    } else if (state.status == EngineStatus.Stopped) {
                        engineWatch.bind(null)
                    }
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? {
        if (intent?.action != TunnelMessages.ACTION) return null
        return messenger.binder
    }

    override fun onDestroy() {
        watch?.cancel()
        engineWatch.bind(null)
        super.onDestroy()
    }

    private val engineWatch = EngineWatch(scope) { engine ->
        scope.launch {
            launch {
                engine.traffic.collect { sample ->
                    broadcast(Message.obtain(null, TunnelMessages.TRAFFIC).apply {
                        data = android.os.Bundle().apply {
                            putLong(TunnelMessages.UP_RATE, sample.upBytesPerSec)
                            putLong(TunnelMessages.DOWN_RATE, sample.downBytesPerSec)
                            putLong(TunnelMessages.UP, sample.upTotal)
                            putLong(TunnelMessages.DOWN, sample.downTotal)
                        }
                    })
                }
            }
            launch {
                engine.connections.collect { list ->
                    broadcast(Message.obtain(null, TunnelMessages.CONNECTIONS).apply {
                        data = android.os.Bundle().apply {
                            putStringArrayList(TunnelMessages.ROWS, ArrayList(list.map { rowOf(it) }))
                        }
                    })
                }
            }
        }
    }

    private fun watchEngine() {
        engineWatch.bind(TunnelRuntime.activeEngine)
    }

    private suspend fun probe(tag: String): Int {
        val engine = TunnelRuntime.activeEngine ?: return -1
        val started = System.currentTimeMillis()
        val waiter = CompletableDeferred<Int>()
        val job = scope.launch {
            val result = engine.urlTestResults.first { it.tag == tag && it.testedAtEpochMs >= started }
            waiter.complete(result.delayMs)
        }
        if (!engine.urlTest(tag)) {
            job.cancel()
            return -1
        }
        return withTimeoutOrNull(5_000) { waiter.await() } ?: -1
    }

    private fun broadcast(message: Message) {
        val snapshot = synchronized(clients) { clients.toList() }
        snapshot.forEach { client ->
            if (!send(client, Message.obtain(message))) {
                synchronized(clients) { clients.remove(client) }
            }
        }
    }

    private fun send(client: Messenger, message: Message): Boolean = try {
        client.send(message)
        true
    } catch (_: RemoteException) {
        false
    }

    private fun stateMessage(state: EngineState): Message = Message.obtain(null, TunnelMessages.STATE).apply {
        data = android.os.Bundle().apply {
            putInt(TunnelMessages.STATUS, state.status.ordinal)
            putString(TunnelMessages.DETAIL, state.message)
        }
    }

    private fun urlTestMessage(request: Int, tag: String, delay: Int): Message =
        Message.obtain(null, TunnelMessages.URLTEST_RESULT).apply {
            data = android.os.Bundle().apply {
                putInt(TunnelMessages.REQUEST, request)
                putString(TunnelMessages.TAG, tag)
                putInt(TunnelMessages.DELAY, delay)
            }
        }

    private fun selectMessage(request: Int, ok: Boolean): Message =
        Message.obtain(null, TunnelMessages.SELECT_RESULT).apply {
            data = android.os.Bundle().apply {
                putInt(TunnelMessages.REQUEST, request)
                putBoolean(TunnelMessages.OK, ok)
            }
        }

    private fun rowOf(connection: LiveConnection): String = listOf(
        connection.id,
        connection.outbound,
        connection.network,
        connection.upTotal.toString(),
        connection.downTotal.toString(),
        connection.destination,
    ).joinToString("\u001f")
}

/**
 * 界面进程里的核心替身。测速和关闭连接转给 :core，速度和连接列表由那边推回来。
 */
object TunnelLink {
    private val remote = RemoteEngine()
    private val requests = AtomicInteger()
    private val pending = ConcurrentHashMap<Int, CompletableDeferred<Int>>()
    private val pendingSelect = ConcurrentHashMap<Int, CompletableDeferred<Boolean>>()
    private var bound = false

    private val incoming = Messenger(Handler(Looper.getMainLooper()) { message ->
        val data = message.data
        data?.classLoader = LiveConnection::class.java.classLoader
        when (message.what) {
            TunnelMessages.STATE -> {
                val status = EngineStatus.entries.getOrNull(data?.getInt(TunnelMessages.STATUS) ?: 0) ?: EngineStatus.Stopped
                if (status == EngineStatus.Started || status == EngineStatus.Starting) {
                    TunnelRuntime.activeEngine = remote
                } else if (status == EngineStatus.Stopped) {
                    TunnelRuntime.activeEngine = null
                }
                TunnelRuntime.state.value = EngineState(status, data?.getString(TunnelMessages.DETAIL))
                true
            }
            TunnelMessages.LOG -> {
                TunnelRuntime.onLog?.invoke(data?.getInt(TunnelMessages.LEVEL) ?: 0, data?.getString(TunnelMessages.LINE).orEmpty())
                true
            }
            TunnelMessages.TRAFFIC -> {
                remote.samples.value = TrafficSample(
                    data?.getLong(TunnelMessages.UP_RATE) ?: 0,
                    data?.getLong(TunnelMessages.DOWN_RATE) ?: 0,
                    data?.getLong(TunnelMessages.UP) ?: 0,
                    data?.getLong(TunnelMessages.DOWN) ?: 0,
                )
                true
            }
            TunnelMessages.CONNECTIONS -> {
                remote.connectionState.value = data?.getStringArrayList(TunnelMessages.ROWS).orEmpty().mapNotNull { parseRow(it) }
                true
            }
            TunnelMessages.URLTEST_RESULT -> {
                val request = data?.getInt(TunnelMessages.REQUEST) ?: return@Handler false
                val delay = data.getInt(TunnelMessages.DELAY)
                val tag = data.getString(TunnelMessages.TAG).orEmpty()
                if (delay >= 0) {
                    remote.results.tryEmit(UrlTestResult(tag, delay, System.currentTimeMillis()))
                }
                pending.remove(request)?.complete(delay)
                true
            }
            TunnelMessages.SELECT_RESULT -> {
                val request = data?.getInt(TunnelMessages.REQUEST) ?: return@Handler false
                pendingSelect.remove(request)?.complete(data.getBoolean(TunnelMessages.OK))
                true
            }
            else -> false
        }
    })

    private var service: Messenger? = null
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            // onBind 在 action 对不上时会返回 null。Messenger(null) 之后 send 会直接 NPE，
            // 界面进程刚起来就会被这条主线程回调打死。
            if (binder == null) {
                service = null
                return
            }
            val messenger = Messenger(binder)
            service = messenger
            val register = Message.obtain(null, TunnelMessages.REGISTER)
            register.replyTo = incoming
            send(register)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            TunnelRuntime.activeEngine = null
            TunnelRuntime.state.value = EngineState(EngineStatus.Stopped, "核心进程已断开")
        }
    }

    fun bind(context: Context) {
        if (bound) return
        bound = true
        val intent = Intent(context, TunnelControlService::class.java).setAction(TunnelMessages.ACTION)
        context.bindService(intent, connection, Context.BIND_AUTO_CREATE)
    }

    fun offerLog(level: Int, line: String) {
        val message = Message.obtain(null, TunnelMessages.LOG)
        message.data = android.os.Bundle().apply {
            putInt(TunnelMessages.LEVEL, level)
            putString(TunnelMessages.LINE, line)
        }
        CoreFanout.send?.invoke(message)
    }

    internal fun requestUrlTest(tag: String): CompletableDeferred<Int> {
        val id = requests.incrementAndGet()
        val waiter = CompletableDeferred<Int>()
        pending[id] = waiter
        val message = Message.obtain(null, TunnelMessages.URLTEST)
        message.replyTo = incoming
        message.data = android.os.Bundle().apply {
            putInt(TunnelMessages.REQUEST, id)
            putString(TunnelMessages.TAG, tag)
        }
        if (!send(message)) {
            pending.remove(id)
            waiter.complete(-1)
        }
        return waiter
    }

    internal fun requestSelect(group: String, outbound: String): CompletableDeferred<Boolean> {
        val id = requests.incrementAndGet()
        val waiter = CompletableDeferred<Boolean>()
        pendingSelect[id] = waiter
        val message = Message.obtain(null, TunnelMessages.SELECT)
        message.replyTo = incoming
        message.data = android.os.Bundle().apply {
            putInt(TunnelMessages.REQUEST, id)
            putString(TunnelMessages.GROUP, group)
            putString(TunnelMessages.OUTBOUND, outbound)
        }
        if (!send(message)) {
            pendingSelect.remove(id)
            waiter.complete(false)
        }
        return waiter
    }

    internal fun requestClose(id: String) {
        val message = Message.obtain(null, TunnelMessages.CLOSE)
        message.data = android.os.Bundle().apply { putString(TunnelMessages.TAG, id) }
        send(message)
    }

    private fun send(message: Message): Boolean {
        val messenger = service ?: return false
        return try {
            messenger.send(message)
            true
        } catch (_: RemoteException) {
            false
        } catch (_: RuntimeException) {
            // Messenger 在 binder 无效时抛 NPE，不能让它冒出主线程。
            false
        }
    }

    private fun parseRow(row: String): LiveConnection? {
        val parts = row.split('\u001f')
        if (parts.size < 6) return null
        return LiveConnection(
            id = parts[0],
            outbound = parts[1],
            network = parts[2],
            upTotal = parts[3].toLongOrNull() ?: 0,
            downTotal = parts[4].toLongOrNull() ?: 0,
            destination = parts[5],
        )
    }
}

/**
 * 引擎换了就取消旧收集。恢复网络会新建 [BoxEngine]，继续订旧流量会让界面停住。
 */
internal class EngineWatch(
    private val scope: CoroutineScope,
    private val start: (BoxEngine) -> Job,
) {
    private var job: Job? = null
    var watched: BoxEngine? = null
        private set

    fun bind(engine: BoxEngine?) {
        if (engine === watched && (engine == null || job?.isActive == true)) return
        job?.cancel()
        watched = engine
        job = if (engine == null) null else start(engine)
    }
}

internal object CoreFanout {
    var send: ((Message) -> Unit)? = null
}

private class RemoteEngine : BoxEngine {
    override val capabilities = EngineCapabilities(libboxLinked = false, urlTest = true, traffic = true)
    override val state = TunnelRuntime.state
    val results = MutableSharedFlow<UrlTestResult>(extraBufferCapacity = 8)
    override val urlTestResults = results.asSharedFlow()
    val samples = MutableStateFlow(TrafficSample())
    override val traffic = samples.asStateFlow()
    val connectionState = MutableStateFlow<List<LiveConnection>>(emptyList())
    override val connections = connectionState.asStateFlow()

    override suspend fun start(configJson: String) = Unit

    override suspend fun reload(configJson: String) = Unit

    override suspend fun stop() = Unit

    override suspend fun urlTest(outboundTag: String): Boolean {
        val delay = TunnelLink.requestUrlTest(outboundTag).await()
        return delay >= 0
    }

    override suspend fun closeConnection(id: String): Boolean {
        TunnelLink.requestClose(id)
        return true
    }

    override suspend fun selectOutbound(group: String, outbound: String): Boolean {
        return withTimeoutOrNull(3_000) { TunnelLink.requestSelect(group, outbound).await() } == true
    }
}
