package io.github.thethreedays.singboxclient.session

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import io.github.thethreedays.singboxclient.HangxianApp
import kotlinx.coroutines.CancellationException
import java.io.IOException
import java.net.UnknownHostException

/**
 * 后台刷新。解析失败和业务拒绝留下旧节点并返回 success。
 * 只有启动未完成或网络暂时失败才 retry。
 */
class MaintenanceWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? HangxianApp ?: return Result.retry()
        if (!app.sessionReady()) return Result.retry()
        return try {
            app.session.runMaintenance()
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            maintenanceResult(error)
        }
    }
}

internal fun maintenanceResult(error: Exception): androidx.work.ListenableWorker.Result {
    // DNS 和套接字失败才值得再试。解析失败、配置损坏再试也是同一结果。
    return if (error is IOException || error is UnknownHostException) {
        androidx.work.ListenableWorker.Result.retry()
    } else {
        androidx.work.ListenableWorker.Result.success()
    }
}
