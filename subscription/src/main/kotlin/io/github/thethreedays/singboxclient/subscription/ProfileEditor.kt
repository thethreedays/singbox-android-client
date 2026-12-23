package io.github.thethreedays.singboxclient.subscription

import java.security.MessageDigest

/**
 * 订阅更新只替换这一份订阅的成员，其他订阅的节点和它们的延迟记录保持不动。
 * 时间 O(n)，n 是节点总数。用 LinkedHashMap 去重并保持订阅顺序，额外空间 O(n)。
 * 304 不走这里：正文没变就不要重新解析、也不要重写节点列表。
 */
object ProfileEditor {
    const val LOCAL_SUBSCRIPTION_ID = "local"

    fun subscriptionIdForUrl(url: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(url.toByteArray(Charsets.UTF_8)).toHex().take(16)
    }

    fun upsert(
        current: ProfileSnapshot,
        subscription: StoredSubscription,
        incoming: List<ProxyNode>,
        nowEpochMs: Long,
    ): Pair<ProfileSnapshot, MergeStats> {
        val previousIds = current.subscriptions
            .firstOrNull { it.id == subscription.id }
            ?.nodeIds
            ?.toHashSet()
            .orEmpty()
        val incomingIds = incoming.mapTo(HashSet(incoming.size)) { it.id }
        val added = incoming.count { it.id !in previousIds }
        val removed = previousIds.count { id ->
            id !in incomingIds && current.subscriptions.none { other ->
                other.id != subscription.id && id in other.nodeIds
            }
        }
        val unchanged = incoming.size - added
        val updatedSubscription = subscription.copy(
            nodeIds = incoming.map { it.id },
            updatedAtEpochMs = nowEpochMs,
        )
        val subscriptions = current.subscriptions
            .filter { it.id != subscription.id } + updatedSubscription
        val pool = LinkedHashMap<String, ProxyNode>(current.nodes.size + incoming.size)
        current.nodes.forEach { pool[it.id] = it }
        incoming.forEach { pool[it.id] = it }
        val ordered = LinkedHashMap<String, ProxyNode>()
        for (item in subscriptions) {
            for (id in item.nodeIds) {
                val node = pool[id] ?: continue
                ordered.putIfAbsent(id, node)
            }
        }
        val ewma = current.ewmaMs.filterKeys { it in ordered }
        val recommended = current.recommendedNodeId?.takeIf { it in ordered }
        val selected = current.selectedNodeId?.takeIf { it in ordered }
        val favorites = current.favoriteIds.filter { it in ordered }
        val pinned = current.pinnedNodeIds.filter { it in ordered }
        val chain = current.chain.filter { it in ordered }
        val groups = current.groups.map { group ->
            val kept = group.nodeIds.filter { it in ordered }
            group.copy(
                nodeIds = kept,
                activeNodeId = group.activeNodeId?.takeIf { it in kept },
            )
        }
        val activeGroupId = current.activeGroupId?.takeIf { id -> groups.any { it.id == id && it.nodeIds.isNotEmpty() } }
        val snapshot = current.copy(
            subscriptions = subscriptions,
            nodes = ordered.values.toList(),
            selectedNodeId = selected,
            recommendedNodeId = recommended,
            ewmaMs = ewma,
            favoriteIds = favorites,
            pinnedNodeIds = pinned,
            chain = chain,
            groups = groups,
            activeGroupId = activeGroupId,
        )
        return snapshot to MergeStats(added, removed, unchanged)
    }
}

object SubscriptionUrl {
    fun check(url: String) {
        val scheme = url.substringBefore("://", "").lowercase()
        if (scheme != "https") {
            throw SubscriptionParseException("只允许 HTTPS 订阅")
        }
        val host = displayHost(url)
        if (host.isNullOrBlank()) throw SubscriptionParseException("订阅缺少主机名")
    }

    /** 只取主机名。路径和查询里经常带着令牌，不能拿来当显示名。 */
    fun displayHost(url: String): String? {
        val withoutScheme = url.substringAfter("://")
        val hostPort = withoutScheme.substringBefore('/').substringBefore('?')
        val host = if (hostPort.contains('@')) hostPort.substringAfterLast('@') else hostPort
        val bare = if (host.startsWith("[")) host.substringAfter('[').substringBefore(']') else host.substringBefore(':')
        return bare.ifBlank { null }
    }
}

object ConditionalRequest {
    fun isNotModified(statusCode: Int): Boolean = statusCode == 304

    fun headers(etag: String?, lastModified: String?): List<Pair<String, String>> {
        val headers = ArrayList<Pair<String, String>>(2)
        if (!etag.isNullOrBlank()) headers += "If-None-Match" to etag
        if (!lastModified.isNullOrBlank()) headers += "If-Modified-Since" to lastModified
        return headers
    }
}
