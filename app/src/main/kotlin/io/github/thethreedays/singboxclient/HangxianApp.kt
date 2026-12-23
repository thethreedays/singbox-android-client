package io.github.thethreedays.singboxclient

import android.app.ActivityManager
import android.app.Application
import android.content.pm.ApplicationInfo
import android.os.Build
import androidx.work.Configuration
import io.github.thethreedays.singboxclient.core.CoreLimits
import io.github.thethreedays.singboxclient.core.EngineStatus
import io.github.thethreedays.singboxclient.engine.EngineModule
import io.github.thethreedays.singboxclient.session.HttpsSubscriptionClient
import io.github.thethreedays.singboxclient.session.LogHub
import io.github.thethreedays.singboxclient.session.PanelHttp
import io.github.thethreedays.singboxclient.session.PanelRepository
import io.github.thethreedays.singboxclient.session.ProfileRepository
import io.github.thethreedays.singboxclient.session.RuleSetFiles
import io.github.thethreedays.singboxclient.session.SessionController
import io.github.thethreedays.singboxclient.session.TunnelSignals
import io.github.thethreedays.singboxclient.storage.SecureBlobStore
import io.github.thethreedays.singboxclient.tunnel.TunnelLink
import io.github.thethreedays.singboxclient.tunnel.TunnelRuntime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

open class HangxianApp : Application(), Configuration.Provider {
    // 会话加载完就会调用 WorkManager.getInstance。默认初始化器没跑到时，
    // 这里让它按需初始化，避免主线程协程抛 IllegalStateException 把进程打死。
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()

    lateinit var session: SessionController
        private set

    fun sessionReady(): Boolean = ::session.isInitialized

    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val text = io.github.thethreedays.singboxclient.core.CrashRedactor.redact(error.stackTraceToString())
                java.io.File(noBackupFilesDir, "crash.log").writeText(text)
            }
            previous?.uncaughtException(thread, error)
        }
        EngineModule.bind(this)
        TunnelRuntime.host = EngineModule
        if (isCoreProcess()) {
            // 核心进程只跑引擎和转发。不建界面会话，避免后台再拉一次订阅。
            TunnelRuntime.onLog = { level, line -> TunnelLink.offerLog(level, line) }
            return
        }
        TunnelLink.bind(this)
        val store = SecureBlobStore(this)
        val debuggable = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val logs = LogHub(if (debuggable) CoreLimits.LOG_RING_DEBUG else CoreLimits.LOG_RING_RELEASE)
        TunnelRuntime.onLog = { level, line -> logs.postCore(level, line) }
        session = SessionController(
            appContext = this,
            repository = ProfileRepository(store),
            store = store,
            http = HttpsSubscriptionClient(),
            logs = logs,
            rules = RuleSetFiles(this),
            panelRepository = PanelRepository(store),
            panelHttp = PanelHttp(),
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope.launch {
            TunnelRuntime.state.collect { state ->
                val connected = state.status == EngineStatus.Started || state.status == EngineStatus.Starting
                TunnelSignals.publish(this@HangxianApp, connected)
            }
        }
    }

    private fun isCoreProcess(): Boolean {
        val name = if (Build.VERSION.SDK_INT >= 28) {
            getProcessName()
        } else {
            val pid = android.os.Process.myPid()
            getSystemService(ActivityManager::class.java).runningAppProcesses
                ?.firstOrNull { it.pid == pid }
                ?.processName
                .orEmpty()
        }
        return name.endsWith(":core")
    }
}
