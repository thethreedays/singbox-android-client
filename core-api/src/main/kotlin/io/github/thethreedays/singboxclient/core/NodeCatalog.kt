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

    fun arrange(items: List<CatalogItem>, query: String, sort: String): List<CatalogItem> {
        val needle = query.trim().lowercase()
        val matched = if (needle.isEmpty()) items else items.filter {
            it.name.lowercase().contains(needle) || it.endpoint.lowercase().contains(needle) || region(it.name, it.endpoint).lowercase().contains(needle)
        }
        return matched.sortedWith(compareBy<CatalogItem> { if (sort == SORT_FAVORITE) !it.favorite else false }
            .thenBy {
                when (sort) {
                    SORT_LATENCY -> it.latencyMs ?: Double.MAX_VALUE
                    SORT_FAVORITE -> it.name.lowercase()
                    else -> it.name.lowercase()
                }
            }
            .thenBy { it.name.lowercase() })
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
