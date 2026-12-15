package io.github.thethreedays.singboxclient.engine

import android.content.Context
import io.github.thethreedays.singboxclient.core.BoxEngine
import io.github.thethreedays.singboxclient.core.EngineCapabilities
import io.github.thethreedays.singboxclient.core.EngineHost
import io.github.thethreedays.singboxclient.core.PlatformBridge

/**
 * libbox 已放进 libs/ 时的引擎入口。和应用模块里的调用点同名，
 * 这样 app 不用在编译期知道当前链的是桩还是真核心。
 */
object EngineModule : EngineHost {
    override val capabilities = EngineCapabilities(libboxLinked = true, urlTest = true, traffic = true)

    @Volatile
    internal var applicationContext: Context? = null

    fun bind(context: Any) {
        applicationContext = (context as Context).applicationContext
    }

    override fun create(bridge: PlatformBridge): BoxEngine {
        val context = applicationContext ?: error("EngineModule.bind 尚未调用")
        return LibboxBoxEngine(context, bridge)
    }
}
