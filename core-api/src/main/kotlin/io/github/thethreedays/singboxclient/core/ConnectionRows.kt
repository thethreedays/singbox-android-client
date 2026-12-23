package io.github.thethreedays.singboxclient.core

/**
 * 连接列表跨进程时用单元分隔符拼成一行。
 * 规则放在最后，旧的 6 段行仍能读，新字段缺了就当没有命中规则。
 */
object ConnectionRows {
    fun encode(connection: LiveConnection): String = listOf(
        connection.id,
        connection.outbound,
        connection.network,
        connection.upTotal.toString(),
        connection.downTotal.toString(),
        connection.destination,
        connection.rule,
    ).joinToString("\u001f")

    fun decode(row: String): LiveConnection? {
        val parts = row.split('\u001f')
        if (parts.size < 6) return null
        return LiveConnection(
            id = parts[0],
            outbound = parts[1],
            network = parts[2],
            upTotal = parts[3].toLongOrNull() ?: 0,
            downTotal = parts[4].toLongOrNull() ?: 0,
            destination = parts[5],
            rule = parts.getOrNull(6).orEmpty(),
        )
    }
}
