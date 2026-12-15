package io.github.thethreedays.singboxclient.session

import io.github.thethreedays.singboxclient.core.LogLevel
import io.github.thethreedays.singboxclient.core.LogRecord
import io.github.thethreedays.singboxclient.core.LogRedactor
import io.github.thethreedays.singboxclient.core.LogRing
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.atomic.AtomicReference

/**
 * 进程内日志。正式包容量小，调试包大一些，两边都不落盘。
 * [revision] 每次追加加一。界面用 conflate 合并突发日志，避免一行一次重组。
 * 写入前先脱敏。导出时再洗一遍，防止某条路径忘了。
 */
class LogHub(
    capacity: Int,
) {
    private val ring = LogRing(capacity)
    private val secrets = AtomicReference<List<String>>(emptyList())
    private val revisions = MutableStateFlow(0)
    val revision: StateFlow<Int> = revisions

    fun setSecrets(values: Collection<String>) {
        secrets.set(values.toList())
    }

    fun post(level: LogLevel, source: String, message: String) {
        val cleaned = LogRedactor.redact(message, secrets.get())
        ring.append(System.currentTimeMillis(), level, source, cleaned)
        revisions.value = revisions.value + 1
    }

    fun postCore(level: Int, message: String) {
        post(coreLevel(level), "核心", message)
    }

    fun snapshot(): List<LogRecord> = ring.snapshot()

    fun clear() {
        ring.clear()
        revisions.value = revisions.value + 1
    }

    fun export(minimum: LogLevel, query: String): String {
        val text = ring.export(minimum, query)
        return LogRedactor.redact(text, secrets.get())
    }

    private fun coreLevel(level: Int): LogLevel = when (level) {
        0, 1, 2 -> LogLevel.ERROR
        3 -> LogLevel.WARN
        4 -> LogLevel.INFO
        else -> LogLevel.DEBUG
    }
}
