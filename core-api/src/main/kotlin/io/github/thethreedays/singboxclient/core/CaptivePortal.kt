package io.github.thethreedays.singboxclient.core

/**
 * 强制门户只认系统标记的那一个网络。
 * 登录交给系统的门户界面，由它绑定到这块物理网络，不在隧道里挖一条直连。
 * 其他流量继续进 TUN。
 */
object CaptivePortal {
    fun affected(networkCapabilities: Set<String>): Boolean = "CAPTIVE_PORTAL" in networkCapabilities
}
