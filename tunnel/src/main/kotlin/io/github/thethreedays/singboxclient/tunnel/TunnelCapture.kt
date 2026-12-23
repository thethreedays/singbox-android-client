package io.github.thethreedays.singboxclient.tunnel

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

/** 按当前模式启动或停掉对应的前台服务。两种服务不同时跑。 */
object TunnelCapture {
    fun start(context: Context, tunEnabled: Boolean) {
        val intent = if (tunEnabled) {
            Intent(context, TunnelVpnService::class.java)
        } else {
            Intent(context, TunnelProxyService::class.java)
        }
        ContextCompat.startForegroundService(context, intent)
    }

    fun recover(context: Context, tunEnabled: Boolean) {
        val intent = if (tunEnabled) {
            Intent(context, TunnelVpnService::class.java).setAction(TunnelVpnService.ACTION_RECOVER)
        } else {
            Intent(context, TunnelProxyService::class.java).setAction(TunnelProxyService.ACTION_RECOVER)
        }
        ContextCompat.startForegroundService(context, intent)
    }

    fun stop(context: Context) {
        // 两种服务都发停止。没在跑的那个会立刻自己停掉，避免切模式后旧服务还留着。
        context.startService(Intent(context, TunnelVpnService::class.java).setAction(TunnelVpnService.ACTION_STOP))
        context.startService(Intent(context, TunnelProxyService::class.java).setAction(TunnelProxyService.ACTION_STOP))
    }
}
