package io.github.thethreedays.singboxclient.subscription

/**
 * 建议用的规则集。只是给界面展示的静态列表，不会在启动时下载，也不会写进配置。
 * 用户点了「添加」才进入 [StoredRuleSet]。直连建议会把匹配到的流量从代理里放出去，
 * 所以必须由用户自己确认，不能因为「看起来合理」就默认打开。
 *
 * 地址指向 sing-box 上游发布的二进制规则集。域名匹配在 .srs 里完成，应用不把表展开成 JSON。
 */
object RuleSetPresets {
    data class Suggestion(
        val title: String,
        val httpsUrl: String,
        val outbound: String,
        val tag: String,
    )

    val all: List<Suggestion> = listOf(
        Suggestion(
            title = "中国大陆域名直连",
            httpsUrl = "https://raw.githubusercontent.com/SagerNet/sing-geosite/rule-set/geosite-cn.srs",
            outbound = "direct",
            tag = "geosite-cn",
        ),
        Suggestion(
            title = "中国大陆 IP 直连",
            httpsUrl = "https://raw.githubusercontent.com/SagerNet/sing-geoip/rule-set/geoip-cn.srs",
            outbound = "direct",
            tag = "geoip-cn",
        ),
        Suggestion(
            title = "广告域名拦截",
            httpsUrl = "https://raw.githubusercontent.com/SagerNet/sing-geosite/rule-set/geosite-category-ads-all.srs",
            outbound = "block",
            tag = "geosite-ads",
        ),
        Suggestion(
            title = "恶意软件域名拦截",
            // SagerNet/sing-geosite 的 rule-set 分支在 2026-12-22 的完整目录里没有 malware/phishing 文件。
            // 这两份来自公开的 Chocolate4U/Iran-sing-box-rules，文件头是 SRS，下载后按现有流程记录 SHA-256，不把会变的上游哈希写死。
            httpsUrl = "https://raw.githubusercontent.com/Chocolate4U/Iran-sing-box-rules/rule-set/geosite-malware.srs",
            outbound = "block",
            tag = "geosite-malware",
        ),
        Suggestion(
            title = "钓鱼域名拦截",
            httpsUrl = "https://raw.githubusercontent.com/Chocolate4U/Iran-sing-box-rules/rule-set/geosite-phishing.srs",
            outbound = "block",
            tag = "geosite-phishing",
        ),
    )

    /** 一键 Web 内容拦截托管的规则集。广告用官方 sing-geosite，恶意软件和钓鱼用上面已核对的公开 .srs。 */
    val webBlock: List<Suggestion> = all.filter { it.tag == "geosite-ads" || it.tag == "geosite-malware" || it.tag == "geosite-phishing" }
}
