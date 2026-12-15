package io.github.thethreedays.singboxclient.tunnel

import android.content.pm.ApplicationInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import io.github.thethreedays.singboxclient.core.LogRedactor
import io.github.thethreedays.singboxclient.core.PlatformBridge
import io.github.thethreedays.singboxclient.core.TunSpec
import io.github.thethreedays.singboxclient.core.TunnelPolicy

/**
 * 把 [TunSpec] 落成系统 TUN。
 *
 * ParcelFileDescriptor 被回收时会关掉文件描述符。必须自己持有它，
 * 不能把 fd 整数交给核心之后就丢掉这个对象。
 */
class TunEstablisher(
    private val service: VpnService,
) : PlatformBridge {
    private var tunFd: ParcelFileDescriptor? = null

    override fun establish(spec: TunSpec): Int {
        val enforced = TunnelPolicy.enforceFullTunnel(spec)
        val builder = service.Builder()
            .setSession("航道")
            .setMtu(enforced.mtu)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(false)
            // 读端来不及收包时让写入阻塞，而不是把包丢掉装成“已经发出去了”。
            // 进程消失后，阻塞的写入会失败。这是锁定模式之外、应用侧能做的止损。
            builder.setBlocking(true)
        }
        // 不调用 allowBypass()。那个开关允许别的应用声明自己不走 VPN，等于开了一扇泄漏门。
        for (address in enforced.addresses) {
            builder.addAddress(address.address, address.prefix)
        }
        for (route in enforced.routes) {
            builder.addRoute(route.address, route.prefix)
        }
        for (dns in enforced.dnsServers) {
            builder.addDnsServer(dns)
        }
        val established = builder.establish()
            ?: error("系统没有授予 VPN 权限，或权限已被收回")
        tunFd?.close()
        tunFd = established
        return established.fd
    }

    override fun protect(fd: Int): Boolean = service.protect(fd)

    override fun requestStop() {
        service.stopSelf()
    }

    override fun onLog(line: String) = onCoreLog(level = 3, line = line)

    override fun onCoreLog(level: Int, line: String) {
        // 正式包也不写 logcat。内存里的日志环由应用接走，而且这里先脱敏。
        val cleaned = LogRedactor.redact(line)
        TunnelRuntime.onLog?.invoke(level, cleaned)
        val debuggable = (service.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (!debuggable) return
        Log.i(TAG, cleaned)
    }

    fun close() {
        tunFd?.close()
        tunFd = null
    }

    private companion object {
        const val TAG = "TunEstablisher"
    }
}
