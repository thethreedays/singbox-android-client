package io.github.thethreedays.singboxclient.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.thethreedays.singboxclient.HangxianApp

/** 开机广播。默认不连接。不读 Wi-Fi 名称。 */
class BootConnect : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val app = context.applicationContext as? HangxianApp ?: return
        if (!app.sessionReady()) return
        // 配置册是异步读的。广播返回前进程可能被收掉，所以用 goAsync 等到 ready 再看开机连接。
        val pending = goAsync()
        app.session.connectOnBoot { pending.finish() }
    }
}
