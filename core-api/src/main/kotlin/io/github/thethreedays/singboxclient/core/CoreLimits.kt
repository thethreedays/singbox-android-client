package io.github.thethreedays.singboxclient.core

/**
 * 移动端上的容量上限。数字集中在这里，是为了改一处就能对照文档，而不是散落在调用点。
 */
object CoreLimits {
    /**
     * Go 的软内存上限（GOMEMLIMIT 风格），不是到点就杀连接。
     * 128MiB 够放下连接表和一份二进制规则集，又不容易把进程顶进 Android 的低内存杀手。
     */
    const val OOM_LIMIT_BYTES: Long = 128L * 1024 * 1024

    /** 核心自己保留的日志行数。少留，是为了敏感片段即使漏进日志也不会在内存里堆太久。 */
    const val LOG_MAX_LINES: Int = 300

    /** 正式包界面日志环。只在内存里，进程结束就没了。 */
    const val LOG_RING_RELEASE: Int = 200

    /** 调试包可以多留一些，方便排障，但仍然有上限，也不写磁盘。 */
    const val LOG_RING_DEBUG: Int = 2_000

    /** 一份 .srs 的上限。二进制规则集不该大到把移动端的堆撑满。 */
    const val RULESET_MAX_BYTES: Int = 20 * 1024 * 1024

    /** 全部本地规则集的总容量上限，防止多份 .srs 叠加撑满 VpnService 进程。 */
    const val RULESET_TOTAL_MAX_BYTES: Long = 48L * 1024 * 1024

    /** 流量和连接的采样间隔。1 秒足够看速度，又不会让界面每秒重组几十次。 */
    const val TRAFFIC_INTERVAL_NS: Long = 1_000_000_000L

    /** 连接表面板最多展示的活动连接。多出来的仍由核心管理，只是不灌进 Compose。 */
    const val CONNECTION_LIST_CAP: Int = 200

    /**
     * sing-box DNS LRU 的容量。小于 1024 时核心会忽略该字段。
     * 查找和淘汰都是均摊 O(1)，空间 O(容量)。
     */
    const val DNS_CACHE_CAPACITY: Int = 4096

    /** 订阅正文上限。超过就拒绝，避免异常响应把堆撑满。空间因此是 O(1) 上限而不是 O(响应)。 */
    const val SUBSCRIPTION_MAX_BYTES: Int = 8 * 1024 * 1024

    /**
     * 延迟探测的并发上限。等待时间大约从 O(n) 降到 O(n / 8)，同时最多占用 8 条阻塞线程。
     * 节点可以上千，不能一个节点一条线程。
     */
    const val LATENCY_CONCURRENCY: Int = 8

    const val LATENCY_TIMEOUT_MS: Int = 5_000

    /** 与 sing-box urltest 的默认 tolerance 相同，单位毫秒。 */
    const val URLTEST_TOLERANCE_MS: Int = 50

    /**
     * EWMA 的新样本权重。0.3 表示历史占 70%，单次抖动不会把节点立刻判成更快或更慢。
     * 每次更新 O(1) 时间、每个节点 O(1) 空间。
     */
    const val EWMA_ALPHA: Double = 0.3

    /**
     * 生成好的 sing-box JSON 缓存条数。一份配置通常几十到几百 KB，4 条大约 1MB 量级。
     * 连接切换会反复用到同一份，缓存把重复生成从每次连接变成参数变化时才做。
     */
    const val CONFIG_CACHE_ENTRIES: Int = 4

    /**
     * 乐观 DNS 缓存允许返回过期答案的最长时间。
     * sing-box 默认 3 天，这里收成 10 分钟：过期答案能少一次往返，但被污染或已轮换的记录不该留这么久。
     */
    const val OPTIMISTIC_DNS_TIMEOUT: String = "10m"
}
