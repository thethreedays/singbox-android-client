package io.github.thethreedays.singboxclient.tunnel

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import androidx.core.app.NotificationCompat
import io.github.thethreedays.singboxclient.core.BoxEngine
import io.github.thethreedays.singboxclient.core.EngineState
import io.github.thethreedays.singboxclient.core.EngineStatus
import io.github.thethreedays.singboxclient.core.LibboxMissingException
import io.github.thethreedays.singboxclient.storage.BlobNames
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
 * 全隧道的前台服务。结构对齐官方 sing-box Android 客户端：
 * 系统 VPN 服务负责 TUN，核心通过平台回调来建立接口和 protect 出站套接字。
 *
 * 配置从加密文件读，不从 Intent 读。Intent 会出现在 dumpsys 里。
 * 通知文案不包含节点名或服务器，锁屏上不该出现访问目标。
 */
class TunnelVpnService : VpnService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var establisher: TunEstablisher? = null
    private var startJob: Job? = null
    private var stopJob: Job? = null
    private val engineLock = Any()
    private var engine: BoxEngine? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopTunnel()
            return START_NOT_STICKY
        }
        startInForeground()
        if (startJob?.isActive == true) return START_STICKY
        startJob = scope.launch { runEngine() }
        // 进程被系统杀掉后尽量拉起来，缩短“始终开启的 VPN”中间没有隧道的窗口。
        return START_STICKY
    }

    override fun onRevoke() {
        // 用户或系统换了别的 VPN。不要立刻重连，否则会和用户的选择对着干。
        TunnelRuntime.state.value = EngineState(EngineStatus.Stopped, "系统已收回 VPN 权限")
        stopTunnel()
    }

    override fun onDestroy() {
        startJob?.cancel()
        val stopping = stopJob
        if (stopping?.isActive == true) {
            // 断开已经在停核心。等它停完再拆服务，避免取消把 closeService 掐掉。
            runBlocking { stopping.join() }
        } else {
            runBlocking(Dispatchers.IO) { releaseEngine() }
        }
        scope.cancel()
        establisher?.close()
        establisher = null
        super.onDestroy()
    }

    private suspend fun runEngine() {
        val bridge = TunEstablisher(this)
        establisher = bridge
        try {
            TunnelRuntime.state.value = EngineState(EngineStatus.Starting)
            val config = SecureBlobStore(this).read(BlobNames.ACTIVE_CONFIG)
                ?: error("没有可连接的配置")
            val host = TunnelRuntime.host ?: error("引擎未注册")
            val created = host.create(bridge)
            synchronized(engineLock) { engine = created }
            TunnelRuntime.activeEngine = created
            created.start(config.toString(Charsets.UTF_8))
            // start 返回后核心仍在跑。一直收集状态，直到断开把这个协程取消。
            created.state.collect { TunnelRuntime.state.value = it }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (missing: LibboxMissingException) {
            // 没有核心就不要 establish()。否则 TUN 会把流量吸进去然后丢掉，等于断网。
            TunnelRuntime.state.value = EngineState(EngineStatus.Stopped, missing.message)
            stopSelf()
        } catch (error: Exception) {
            TunnelRuntime.state.value = EngineState(EngineStatus.Stopped, "连接失败")
            bridge.onLog(error.message ?: "connect failed")
            stopSelf()
        }
    }

    private fun stopTunnel() {
        if (stopJob?.isActive == true) return
        stopJob = scope.launch {
            // NonCancellable：onDestroy 取消作用域时，已经开始的 closeService 仍要跑完。
            withContext(NonCancellable) { releaseEngine() }
            TunnelRuntime.state.value = EngineState(EngineStatus.Stopped)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private suspend fun releaseEngine() {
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

    private fun startInForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "隧道", NotificationManager.IMPORTANCE_LOW)
            manager.createNotificationChannel(channel)
        }
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, TunnelVpnService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("航道")
            .setContentText("航道正在保护网络连接")
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setOngoing(true)
            .addAction(0, "断开", stop)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val ACTION_STOP = "io.github.thethreedays.singboxclient.action.STOP"
        private const val CHANNEL_ID = "hangxian-tunnel"
        private const val NOTIFICATION_ID = 1
    }
}
