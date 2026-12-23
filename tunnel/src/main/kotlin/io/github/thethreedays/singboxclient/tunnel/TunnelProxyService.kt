package io.github.thethreedays.singboxclient.tunnel

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import io.github.thethreedays.singboxclient.core.BoxEngine
import io.github.thethreedays.singboxclient.core.EngineState
import io.github.thethreedays.singboxclient.core.EngineStatus
import io.github.thethreedays.singboxclient.core.LibboxMissingException
import io.github.thethreedays.singboxclient.storage.BlobNames
import io.github.thethreedays.singboxclient.storage.BlobRead
import io.github.thethreedays.singboxclient.storage.SecureBlobStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/**
 * 仅本地代理的前台服务。不继承 VpnService，也不调用 establish。
 * 配置仍从加密文件读。通知只写本地代理端口，不写节点名或服务器。
 */
class TunnelProxyService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var startJob: Job? = null
    private var stopJob: Job? = null
    private val engineLock = Any()
    @Volatile
    private var engine: BoxEngine? = null
    private var speedJob: Job? = null
    private var notice = "本地代理端口 7890"
    private var lastPostedNotice = ""
    private var channelCreated = false
    private val stopPendingIntent: PendingIntent by lazy {
        PendingIntent.getService(
            this,
            2,
            Intent(this, TunnelProxyService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopProxy()
            return START_NOT_STICKY
        }
        startInForeground()
        if (intent?.action == ACTION_RECOVER && engine != null) {
            startJob?.cancel()
            startJob = scope.launch {
                releaseEngine()
                runEngine()
            }
            return START_STICKY
        }
        if (startJob?.isActive == true) return START_STICKY
        startJob = scope.launch { runEngine() }
        return START_STICKY
    }

    override fun onDestroy() {
        startJob?.cancel()
        val stopping = stopJob
        if (stopping?.isActive == true) {
            runBlocking { kotlinx.coroutines.withTimeoutOrNull(3_000) { stopping.join() } }
        } else {
            runBlocking(Dispatchers.IO) { kotlinx.coroutines.withTimeoutOrNull(3_000) { releaseEngine() } }
        }
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun runEngine() {
        val bridge = ProxyBridge(this)
        try {
            TunnelRuntime.state.value = EngineState(EngineStatus.Starting)
            val stored = SecureBlobStore(this).readResult(BlobNames.ACTIVE_CONFIG)
            val config = when (stored) {
                BlobRead.Missing -> error("没有可连接的配置")
                is BlobRead.Unreadable -> error("连接配置无法解密")
                is BlobRead.Ok -> stored.bytes.toString(Charsets.UTF_8)
            }
            if (hasTunInbound(config)) {
                // 仅本地代理的配置里不该有 tun。有的话宁可停，也不要在这个服务里建接口。
                error("仅本地代理配置里出现了 TUN")
            }
            notice = proxyNotice(config)
            startInForeground()
            val host = TunnelRuntime.host ?: error("引擎未注册")
            val created = host.create(bridge)
            synchronized(engineLock) { engine = created }
            TunnelRuntime.activeEngine = created
            created.start(config)
            speedJob?.cancel()
            speedJob = scope.launch {
                created.traffic.collect { sample ->
                    val power = getSystemService(android.os.PowerManager::class.java)
                    if (power != null && !power.isInteractive) return@collect
                    val next = "本地代理 · 上行 ${sample.upBytesPerSec / 1024} KiB/s · 下行 ${sample.downBytesPerSec / 1024} KiB/s"
                    if (next == lastPostedNotice) return@collect
                    notice = next
                    lastPostedNotice = next
                    val manager = getSystemService(NotificationManager::class.java)
                    ensureChannel(manager)
                    manager.notify(NOTIFICATION_ID, buildNotification())
                }
            }
            created.state.collect { TunnelRuntime.state.value = it }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (missing: LibboxMissingException) {
            TunnelRuntime.state.value = EngineState(EngineStatus.Stopped, missing.message)
            stopSelf()
        } catch (error: Exception) {
            val detail = io.github.thethreedays.singboxclient.core.LogRedactor.redact(error.message ?: "连接失败")
            TunnelRuntime.state.value = EngineState(EngineStatus.Stopped, detail.take(120))
            bridge.onLog(detail)
            stopSelf()
        }
    }

    private fun stopProxy() {
        startJob?.cancel()
        if (stopJob?.isActive == true) return
        stopJob = scope.launch {
            withContext(NonCancellable) { releaseEngine() }
            TunnelRuntime.state.value = EngineState(EngineStatus.Stopped)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private suspend fun releaseEngine() {
        speedJob?.cancel()
        speedJob = null
        val current = synchronized(engineLock) {
            val held = engine
            engine = null
            held
        }
        if (TunnelRuntime.activeEngine === current) {
            TunnelRuntime.activeEngine = null
        }
        try {
            current?.stop()
        } catch (_: Exception) {
        }
    }

    private fun ensureChannel(manager: NotificationManager) {
        if (channelCreated) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "本地代理", NotificationManager.IMPORTANCE_LOW)
            manager.createNotificationChannel(channel)
        }
        channelCreated = true
    }

    private fun buildNotification(): android.app.Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("航道")
            .setContentText(notice)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setOngoing(true)
            .addAction(0, "断开", stopPendingIntent)
            .build()

    private fun startInForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        ensureChannel(manager)
        lastPostedNotice = notice
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val ACTION_STOP = "io.github.thethreedays.singboxclient.action.PROXY_STOP"
        const val ACTION_RECOVER = "io.github.thethreedays.singboxclient.action.PROXY_RECOVER"
        private const val CHANNEL_ID = "hangxian-proxy"
        private const val NOTIFICATION_ID = 2

        internal fun hasTunInbound(config: String): Boolean = runCatching {
            val root = org.json.JSONObject(config)
            val inbounds = root.optJSONArray("inbounds") ?: return@runCatching false
            for (i in 0 until inbounds.length()) {
                val obj = inbounds.optJSONObject(i) ?: continue
                if (obj.optString("type") == "tun") return@runCatching true
            }
            false
        }.getOrDefault(false)

        internal fun proxyNotice(config: String): String {
            return runCatching {
                val root = org.json.JSONObject(config)
                val inbound = root.optJSONArray("inbounds")?.optJSONObject(0)
                val port = inbound?.optInt("listen_port", 7890) ?: 7890
                val listen = inbound?.optString("listen", "127.0.0.1") ?: "127.0.0.1"
                if (listen == "0.0.0.0") "本地代理 0.0.0.0:$port" else "本地代理 127.0.0.1:$port"
            }.getOrElse { "本地代理 127.0.0.1:7890" }
        }
    }
}
