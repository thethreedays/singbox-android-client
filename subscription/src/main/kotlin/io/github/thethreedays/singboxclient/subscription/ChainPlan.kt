package io.github.thethreedays.singboxclient.subscription

/**
 * 多跳。用户看到的顺序是入口在前、出口在后。
 * sing-box 的 detour 是「通过谁去拨号」，所以出口的 detour 指向它前面那一跳，入口自己不写 detour。
 * 少于两跳就当没有链，避免一个节点给自己套 detour。
 */
object ChainPlan {
    fun detourByTag(nodes: List<ProxyNode>, chainIds: List<String>): Map<String, String> {
        val byId = nodes.associateBy { it.id }
        val hops = chainIds.mapNotNull { byId[it] }.distinctBy { it.id }
        if (hops.size < 2) return emptyMap()
        val detours = LinkedHashMap<String, String>(hops.size - 1)
        for (index in 1 until hops.size) {
            detours[hops[index].tag] = hops[index - 1].tag
        }
        return detours
    }

    fun exitId(chainIds: List<String>, nodes: List<ProxyNode>): String? {
        val known = nodes.map { it.id }.toHashSet()
        return chainIds.lastOrNull { it in known }?.takeIf { chainIds.count { it in known } >= 2 }
    }
}
