package io.github.thethreedays.singboxclient.ui

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.thethreedays.singboxclient.session.TunnelSignals

/**
 * 快捷开关只显示「航道」和连没连上。副标题也不写节点。
 * API 28 及以下没有副标题，只改状态颜色。
 */
class HangxianTile : TileService() {
    override fun onStartListening() {
        val tile = qsTile ?: return
        val connected = TunnelSignals.read(this)
        val lang = resolveLang(tileLanguage(this))
        tile.label = UiText.display(lang, "航道")
        tile.state = if (connected) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= 29) {
            tile.subtitle = UiText.display(lang, if (connected) "保护中" else "未连接")
        }
        tile.updateTile()
    }

    override fun onClick() {
        val running = TunnelSignals.read(this)
        if (!running && TunnelSignals.tunEnabled(this) && android.net.VpnService.prepare(this) != null) {
            val intent = android.content.Intent(this, MainActivity::class.java)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pending = android.app.PendingIntent.getActivity(
                    this,
                    0,
                    intent,
                    android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
                )
                startActivityAndCollapse(pending)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
            return
        }
        TunnelSignals.toggle(this)
    }

    companion object {
        fun requestUpdate(context: android.content.Context) {
            requestListeningState(context, android.content.ComponentName(context, HangxianTile::class.java))
        }
    }
}
