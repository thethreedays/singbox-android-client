package io.github.thethreedays.singboxclient.subscription

/**
 * 去重按协议、服务器、端口和凭据参数。名字不同但连的是同一出口，只留先出现的那一个。
 */
object NodeDedup {
    fun key(node: ProxyNode): String = listOf(
        node.protocol,
        node.server,
        node.port.toString(),
        node.secret,
        node.method.orEmpty(),
        node.network.orEmpty(),
        node.path.orEmpty(),
        node.host.orEmpty(),
        node.sni.orEmpty(),
        node.alpn.orEmpty(),
        node.flow.orEmpty(),
        node.congestion.orEmpty(),
        node.tls.toString(),
        node.realityPublicKey.orEmpty(),
        node.realityShortId.orEmpty(),
        node.peerPublicKey.orEmpty(),
        node.preSharedKey.orEmpty(),
        node.localAddress.orEmpty(),
        node.hopPorts.orEmpty(),
        node.alterId.toString(),
    ).joinToString("\u001f")

    fun dedupe(nodes: List<ProxyNode>): Pair<List<ProxyNode>, Int> {
        val seen = HashSet<String>()
        val kept = ArrayList<ProxyNode>(nodes.size)
        for (node in nodes) {
            if (seen.add(key(node))) kept += node
        }
        return kept to (nodes.size - kept.size)
    }

    /** 去掉重复节点，并把选中、收藏、置顶、链路和策略组里的旧 id 改到留下的那个。 */
    fun apply(snapshot: ProfileSnapshot): Pair<ProfileSnapshot, Int> {
        val keptByKey = LinkedHashMap<String, ProxyNode>()
        val remap = HashMap<String, String>()
        for (node in snapshot.nodes) {
            val existing = keptByKey[key(node)]
            if (existing == null) {
                keptByKey[key(node)] = node
                remap[node.id] = node.id
            } else {
                remap[node.id] = existing.id
            }
        }
        val removed = snapshot.nodes.size - keptByKey.size
        if (removed == 0) return snapshot to 0
        fun keep(id: String?) = id?.let { remap[it] }?.takeIf { mapped -> keptByKey.values.any { it.id == mapped } }
        fun keepAll(ids: List<String>) = ids.mapNotNull { remap[it] }.distinct()
        val nodes = keptByKey.values.toList()
        val ids = nodes.map { it.id }.toSet()
        return snapshot.copy(
            nodes = nodes,
            subscriptions = snapshot.subscriptions.map { item ->
                item.copy(nodeIds = keepAll(item.nodeIds).filter { it in ids })
            },
            selectedNodeId = keep(snapshot.selectedNodeId),
            recommendedNodeId = keep(snapshot.recommendedNodeId),
            favoriteIds = keepAll(snapshot.favoriteIds),
            pinnedNodeIds = keepAll(snapshot.pinnedNodeIds),
            chain = keepAll(snapshot.chain),
            groups = snapshot.groups.map { group ->
                group.copy(nodeIds = keepAll(group.nodeIds), activeNodeId = keep(group.activeNodeId))
            },
            ewmaMs = buildMap {
                snapshot.ewmaMs.forEach { (id, value) ->
                    val mapped = remap[id] ?: return@forEach
                    if (mapped in ids) putIfAbsent(mapped, value)
                }
            },
            activeGroupId = snapshot.activeGroupId?.takeIf { id -> snapshot.groups.any { it.id == id } },
        ) to removed
    }
}
