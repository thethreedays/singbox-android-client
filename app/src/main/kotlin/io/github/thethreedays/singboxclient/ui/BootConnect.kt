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
        if (!app.session.shouldConnectOnBoot()) return
        app.session.connect()
    }
}
