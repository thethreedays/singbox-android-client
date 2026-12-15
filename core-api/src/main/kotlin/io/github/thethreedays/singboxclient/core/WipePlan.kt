package io.github.thethreedays.singboxclient.core

/**
 * 紧急擦除要删的名字。配置、活动隧道配置、面板令牌、流量历史都在这份清单里。
 * Keystore 别名删掉之后，残留密文也解不开。
 */
object WipePlan {
    const val KEY_ALIAS = "hangxian.profile.v1"
    val blobs = listOf("profile.bin", "active-config.bin", "panel.bin", "traffic.bin")
}
