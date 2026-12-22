package io.github.thethreedays.singboxclient.core

/**
 * 节点列表的搜索、排序和地区归类。纯函数，不读网络名称。
 * 地区只从节点名字和服务器域名推断，不查询 IP 归属。一次整理是 O(n log n)。
 */
data class CatalogItem(
    val id: String,
    val name: String,
    val endpoint: String,
    val latencyMs: Double?,
    val favorite: Boolean,
    val pinned: Boolean = false,
    val timedOut: Boolean = false,
    val subscription: String = "",
)

object NodeCatalog {
    const val SORT_NAME = "name"
    const val SORT_LATENCY = "latency"
    const val SORT_FAVORITE = "favorite"

    fun region(name: String, endpoint: String): String {
        val text = "$name $endpoint".lowercase()
        for ((code, words) in REGIONS) {
            if (words.any { word -> text.contains(word) }) return code
        }
        return "其他"
    }

    fun flag(region: String): String = FLAGS[region] ?: ""

    fun arrange(
        items: List<CatalogItem>,
        query: String,
        sort: String,
        hideTimedOut: Boolean = false,
    ): List<CatalogItem> {
        val needle = query.trim().lowercase()
        val matched = items.filter { item ->
            if (hideTimedOut && item.timedOut) return@filter false
            needle.isEmpty() ||
                item.name.lowercase().contains(needle) ||
                item.endpoint.lowercase().contains(needle) ||
                region(item.name, item.endpoint).lowercase().contains(needle)
        }
        // 置顶永远在最前。延迟排序时超时排在未测试后面，避免失败节点插进可用列表中间。
        return matched.sortedWith(
            compareBy<CatalogItem> { !it.pinned }
                .thenBy { if (sort == SORT_FAVORITE) !it.favorite else false }
                .thenBy {
                    when (sort) {
                        SORT_LATENCY -> when {
                            it.timedOut -> Double.MAX_VALUE
                            it.latencyMs == null -> Double.MAX_VALUE - 1
                            else -> it.latencyMs
                        }
                        else -> 0.0
                    }
                }
                .thenBy { it.name.lowercase() },
        )
    }

    const val GROUP_REGION = "region"
    const val GROUP_SUBSCRIPTION = "subscription"

    /** 置顶单独一组，其余按地区或订阅来源。空订阅归到「手动」。 */
    fun sections(items: List<CatalogItem>, groupBy: String): List<Pair<String, List<CatalogItem>>> {
        val pinned = items.filter { it.pinned }
        val rest = items.filter { !it.pinned }
        val grouped = rest.groupBy { item ->
            if (groupBy == GROUP_SUBSCRIPTION) item.subscription.ifBlank { "手动" }
            else region(item.name, item.endpoint)
        }
        val sections = ArrayList<Pair<String, List<CatalogItem>>>()
        if (pinned.isNotEmpty()) sections += "置顶" to pinned
        grouped.toSortedMap().forEach { (title, members) -> sections += title to members }
        return sections
    }

    private val REGIONS = listOf(
        "HK" to listOf("[hk]", "香港", ".hk"),
        "JP" to listOf("[jp]", "日本", ".jp"),
        "US" to listOf("[us]", "美国", ".us"),
        "SG" to listOf("[sg]", "新加坡", ".sg"),
        "TW" to listOf("[tw]", "台湾", "台灣", ".tw"),
        "KR" to listOf("[kr]", "韩国", "韓國", ".kr"),
        "DE" to listOf("[de]", "德国", "德國", ".de"),
        "GB" to listOf("[gb]", "英国", "英國", ".uk"),
        "NL" to listOf("[nl]", "荷兰", "荷蘭", ".nl"),
        "CN" to listOf("[cn]", "中国", "中國", ".cn"),
    )

    private val FLAGS = mapOf(
        "HK" to "🇭🇰",
        "JP" to "🇯🇵",
        "US" to "🇺🇸",
        "SG" to "🇸🇬",
        "TW" to "🇹🇼",
        "KR" to "🇰🇷",
        "DE" to "🇩🇪",
        "GB" to "🇬🇧",
        "NL" to "🇳🇱",
        "CN" to "🇨🇳",
    )
}
