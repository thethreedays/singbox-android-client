package io.github.thethreedays.singboxclient.session

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import io.github.thethreedays.singboxclient.HangxianApp
import kotlinx.coroutines.CancellationException

/**
 * 后台刷新。失败时由 [io.github.thethreedays.singboxclient.subscription.RefreshPolicy] 留下旧节点，
 * 这里返回 success，避免一次网络错误把 WorkManager 打进重试、反复请求订阅地址。
 */
class MaintenanceWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val session = (applicationContext as HangxianApp).session
        return try {
            session.runMaintenance()
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
