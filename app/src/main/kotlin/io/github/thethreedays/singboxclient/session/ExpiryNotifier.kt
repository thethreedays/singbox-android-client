package io.github.thethreedays.singboxclient.session

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import io.github.thethreedays.singboxclient.R

/**
 * 到期提醒只留在本机通知里。不把「快到期了」回传给面板，也不带订阅地址。
 */
object ExpiryNotifier {
    fun show(context: Context, text: String) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(CHANNEL, "套餐提醒", NotificationManager.IMPORTANCE_DEFAULT)
        manager.createNotificationChannel(channel)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("航道")
            .setContentText(text)
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(NOTICE_ID, notification) }
    }

    private const val CHANNEL = "hangxian-expiry"
    private const val NOTICE_ID = 42
}
