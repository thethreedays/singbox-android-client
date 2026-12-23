package io.github.thethreedays.singboxclient.subscription

/**
 * 实时连接的目的地常带端口。规则只接受域名或 IP，所以先剥掉端口再校验。
 */
object ConnectionMatch {
    fun hostOf(destination: String): String? {
        val raw = destination.trim()
        if (raw.isEmpty()) return null
        val host = when {
            raw.startsWith("[") -> raw.substringAfter("[").substringBefore("]")
            raw.count { it == ':' } == 1 -> raw.substringBefore(':')
            else -> raw
        }.trim().trimEnd('.')
        if (host.isEmpty()) return null
        return host.takeIf { CustomRoutes.ruleOk(CustomRule(it, "proxy")) }
    }
}
