package io.github.thethreedays.singboxclient.core

/**
 * 固定容量的日志环。满了就丢掉最旧的一行，空间是 O(容量)，追加是 O(1)。
 * 用数组双端队列而不是无限 List，是为了正式包里敏感片段即使漏进来也不会越堆越大。
 * 不写磁盘。导出时再过滤一次，调用方拿到的文本和界面上看到的是同一套脱敏结果。
 */
class LogRing(
    val capacity: Int,
) {
    init {
        require(capacity > 0) { "日志环容量必须大于 0" }
    }

    private val lines = ArrayDeque<LogRecord>(capacity)
    private var nextId = 1L

    @Synchronized
    fun append(epochMs: Long, level: LogLevel, source: String, message: String): LogRecord {
        if (lines.size == capacity) lines.removeFirst()
        val record = LogRecord(nextId++, epochMs, level, source, message)
        lines.addLast(record)
        return record
    }

    @Synchronized
    fun clear() {
        lines.clear()
    }

    /** 复制一份不可变列表给界面。复制是 O(容量)，容量有上限，而且界面会合并短时间里的多次更新。 */
    @Synchronized
    fun snapshot(): List<LogRecord> = lines.toList()

    @Synchronized
    fun export(minimum: LogLevel, query: String): String {
        val needle = query.trim()
        return lines.asSequence()
            .filter { it.level.ordinal >= minimum.ordinal }
            .filter { needle.isEmpty() || it.message.contains(needle, ignoreCase = true) || it.source.contains(needle, ignoreCase = true) }
            .joinToString("\n") { "${it.level.name} ${it.source} ${it.message}" }
    }
}

enum class LogLevel {
    DEBUG,
    INFO,
    WARN,
    ERROR,
}

data class LogRecord(
    val id: Long,
    val epochMs: Long,
    val level: LogLevel,
    val source: String,
    val message: String,
)
