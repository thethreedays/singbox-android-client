package io.github.thethreedays.singboxclient.session

import io.github.thethreedays.singboxclient.core.CrashRedactor
import kotlinx.coroutines.CancellationException

/**
 * 安全页和诊断页会读系统设置、网络和包信息。ColorOS / Android 16 上这些调用可能直接抛错。
 * 失败时留下警告，不把进程打死。取消必须继续抛出，否则协程停不下来。
 */
internal object GuardedCall {
    fun <T> orElse(fallback: T, block: () -> T): T {
        return try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            fallback
        }
    }

    fun warning(action: String, error: Throwable): String {
        val detail = CrashRedactor.redact(error.message ?: error.javaClass.simpleName).take(120)
        return "$action 没有完成：$detail"
    }
}
