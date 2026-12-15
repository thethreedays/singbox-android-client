package io.github.thethreedays.singboxclient.core

data class Cidr(
    val address: String,
    val prefix: Int,
)

/**
 * 建立 TUN 前的期望。libbox 回调和本地策略都先汇总成这个结构，再交给 [TunnelPolicy]。
 * 用数据而不是直接碰 VpnService.Builder，策略才能在 JVM 单元测试里验证。
 */
data class TunSpec(
    val mtu: Int,
    val addresses: List<Cidr>,
    val routes: List<Cidr>,
    val excludeRoutes: List<Cidr> = emptyList(),
    val dnsServers: List<String> = emptyList(),
)

/**
 * 隧道进程向核心提供的平台能力。实现在 :tunnel，libbox 适配器只调用它，不反向依赖服务类。
 */
interface PlatformBridge {
    fun establish(spec: TunSpec): Int

    /** 让核心的出站套接字绕过 TUN。失败就必须让调用方知道，否则流量会在隧道里打转。 */
    fun protect(fd: Int): Boolean

    fun onLog(line: String)

    /** 带级别的核心日志。默认丢掉级别，旧实现不用改。 */
    fun onCoreLog(level: Int, line: String) {
        onLog(line)
    }

    /** 核心要求进程退出隧道时调用。默认空实现，给还不掌握服务生命周期的测试用。 */
    fun requestStop() {}
}
