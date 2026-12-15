package io.github.thethreedays.singboxclient.core

/**
 * 系统「始终开启 VPN」和「未连接 VPN 时阻断」是系统设置，应用读不到开关本身，
 * 只能读当前登记的包名。对不上自己的包名就当成没打开，并引导用户去系统 VPN 设置。
 * 不在这里改系统设置：没有那个权限，也不该静默替用户打开。
 */
data class LockdownState(
    val alwaysOn: Boolean,
    val blockWithoutVpn: Boolean,
)

object VpnLockdown {
    fun assess(alwaysOnPackage: String?, lockdownValue: String?, ourPackage: String): LockdownState {
        val alwaysOn = alwaysOnPackage == ourPackage && ourPackage.isNotBlank()
        val blocked = alwaysOn && lockdownValue == "1"
        return LockdownState(alwaysOn, blocked)
    }
}
