package io.github.thethreedays.singboxclient.ui

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import io.github.thethreedays.singboxclient.R

/**
 * API 33 起系统能弹出添加磁贴的对话框。更早的版本只能告诉用户去通知栏编辑。
 */
object TileAdd {
    fun supportsSystemPrompt(sdk: Int = Build.VERSION.SDK_INT): Boolean = sdk >= 33

    fun request(context: Context, onResult: (Int) -> Unit = {}): Boolean {
        // 直接比较 SDK，lint 才能看到 API 33 的调用已经被挡住。
        if (Build.VERSION.SDK_INT < 33) return false
        val manager = context.getSystemService(StatusBarManager::class.java) ?: return false
        val component = ComponentName(context, HangxianTile::class.java)
        val icon = Icon.createWithResource(context, R.drawable.ic_launcher)
        manager.requestAddTileService(component, "航道", icon, context.mainExecutor) { result ->
            onResult(result)
        }
        return true
    }
}
