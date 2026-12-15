package io.github.thethreedays.singboxclient

import android.app.Application
import io.github.thethreedays.singboxclient.engine.EngineModule
import io.github.thethreedays.singboxclient.session.HttpsSubscriptionClient
import io.github.thethreedays.singboxclient.session.ProfileRepository
import io.github.thethreedays.singboxclient.session.SessionController
import io.github.thethreedays.singboxclient.storage.SecureBlobStore
import io.github.thethreedays.singboxclient.tunnel.TunnelRuntime

class HangxianApp : Application() {
    lateinit var session: SessionController
        private set

    override fun onCreate() {
        super.onCreate()
        // 服务跑在同一个进程里。先绑定引擎，再让界面去读 capabilities。
        EngineModule.bind(this)
        TunnelRuntime.host = EngineModule
        val store = SecureBlobStore(this)
        session = SessionController(
            appContext = this,
            repository = ProfileRepository(store),
            store = store,
            http = HttpsSubscriptionClient(),
        )
    }
}
