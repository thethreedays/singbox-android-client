package io.github.thethreedays.singboxclient

import android.app.Application
import android.content.pm.ApplicationInfo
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
import io.github.thethreedays.singboxclient.tunnel.TunnelRuntime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class HangxianApp : Application() {
    lateinit var session: SessionController
        private set

    override fun onCreate() {
        super.onCreate()
        // 服务跑在同一个进程里。先绑定引擎，再让界面去读 capabilities。
        EngineModule.bind(this)
        TunnelRuntime.host = EngineModule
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
}
