package io.github.thethreedays.singboxclient.subscription

/**
 * 订阅拉取走哪条路。
 * 自动先直连，失败后再走本地代理；仅直连绝不改道；仅代理不先暴露订阅地址给直连路径。
 */
object FetchPolicy {
    const val AUTO = "auto"
    const val DIRECT = "direct"
    const val PROXY = "proxy"
    val MODES = setOf(AUTO, DIRECT, PROXY)

    const val UA_DEFAULT = "default"
    const val UA_SINGBOX = "sing-box"
    const val UA_CLASH = "clash-meta"
    val USER_AGENTS = setOf(UA_DEFAULT, UA_SINGBOX, UA_CLASH)

    const val LOCAL_PROXY_HOST = "127.0.0.1"
    const val LOCAL_PROXY_PORT = 10808
    /** 仅本地代理模式的 mixed 端口。和隧道模式下的局域网共享端口分开，避免两套入口混用。 */
    const val PROXY_ONLY_PORT = 7890

    fun normalize(mode: String?): String = mode?.takeIf { it in MODES } ?: AUTO

    /** 空字符串表示跟随当前配置的全局默认。 */
    fun resolve(override: String?, global: String): String {
        val chosen = override?.trim().orEmpty()
        return if (chosen in MODES) chosen else normalize(global)
    }

    fun userAgent(choice: String?): String = when (choice) {
        UA_SINGBOX -> "sing-box"
        UA_CLASH -> "clash-meta"
        else -> "Hangxian/0.1"
    }

    fun normalizeUserAgent(choice: String?): String = choice?.takeIf { it in USER_AGENTS } ?: UA_DEFAULT

    /**
     * 自动模式：直连失败后，隧道已开或本地代理能连上才改走代理。
     * 仅直连失败就停。仅代理在代理不可达时也不偷偷改直连。
     */
    fun attempts(mode: String, tunnelActive: Boolean, proxyReachable: Boolean): List<String> {
        return when (normalize(mode)) {
            DIRECT -> listOf(DIRECT)
            PROXY -> if (tunnelActive || proxyReachable) listOf(PROXY) else emptyList()
            else -> buildList {
                add(DIRECT)
                if (tunnelActive || proxyReachable) add(PROXY)
            }
        }
    }

    fun wantsLocalProxy(global: String, overrides: List<String> = emptyList()): Boolean {
        if (normalize(global) != DIRECT) return true
        return overrides.any { resolve(it, global) != DIRECT }
    }
}
