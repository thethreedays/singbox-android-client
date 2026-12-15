package io.github.thethreedays.singboxclient.session

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import io.github.thethreedays.singboxclient.subscription.StoredRuleSet
import java.util.concurrent.TimeUnit

/**
 * 一个周期任务同时刷新订阅和到期的规则集，避免两套闹钟把设备叫醒两次。
 * 需要网络，并且电量过低时不跑。不要求不计费网络：机场客户端经常就在移动网络上用。
 * 间隔为 0 就取消任务。WorkManager 的最小周期是 15 分钟，这里的选项都是小时，满足这个下限。
 */
object MaintenanceScheduler {
    private const val NAME = "hangxian-maintenance"

    fun periodHours(subscriptionHours: Int, ruleSets: List<StoredRuleSet>): Int {
        val ruleHours = ruleSets.map { it.intervalHours }.filter { it > 0 }.minOrNull()
        return listOfNotNull(subscriptionHours.takeIf { it > 0 }, ruleHours).minOrNull() ?: 0
    }

    fun sync(context: Context, hours: Int) {
        val manager = WorkManager.getInstance(context)
        if (hours <= 0) {
            manager.cancelUniqueWork(NAME)
            return
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(true)
            .build()
        val request = PeriodicWorkRequestBuilder<MaintenanceWorker>(hours.toLong(), TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        manager.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
    }
}
