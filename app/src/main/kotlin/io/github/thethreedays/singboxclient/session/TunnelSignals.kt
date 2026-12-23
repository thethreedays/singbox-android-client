package io.github.thethreedays.singboxclient.session

import android.content.Context
import android.content.Intent
import android.net.VpnService
import androidx.glance.appwidget.updateAll
import io.github.thethreedays.singboxclient.core.EngineStatus
import io.github.thethreedays.singboxclient.tunnel.TunnelCapture
import io.github.thethreedays.singboxclient.tunnel.TunnelRuntime
import io.github.thethreedays.singboxclient.ui.HangxianWidget
import io.github.thethreedays.singboxclient.ui.MainActivity

/**
 * 磁贴和小组件只共享一个布尔值：连上了没有。
 * 不放节点名、服务器或订阅地址。锁屏上的小组件也会读这份偏好，所以它必须没有敏感内容。
 * 偏好在应用的私有目录，备份规则又排除了 sharedpref，不会被系统备份带走。
 */
object TunnelSignals {
    private const val PREFS = "hangxian-ui"
    private const val KEY = "connected"
    private const val TUN = "tun"

    fun read(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)

    suspend fun publish(context: Context, connected: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY, connected)
            .apply()
        HangxianWidget().updateAll(context)
        io.github.thethreedays.singboxclient.ui.HangxianTile.requestUpdate(context)
    }

    fun publishMode(context: Context, tunEnabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(TUN, tunEnabled)
            .apply()
    }

    fun tunEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(TUN, true)

    fun toggle(context: Context) {
        val running = TunnelRuntime.state.value.status == EngineStatus.Started ||
            TunnelRuntime.state.value.status == EngineStatus.Starting
        if (running) {
            TunnelCapture.stop(context)
            return
        }
        val tun = tunEnabled(context)
        if (tun) {
            val consent = VpnService.prepare(context)
            if (consent != null) {
                // 还没授权时不在磁贴里弹系统对话框。回到应用，让用户看见说明再授权。
                context.startActivity(
                    Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                return
            }
        }
        TunnelCapture.start(context, tun)
    }
}
