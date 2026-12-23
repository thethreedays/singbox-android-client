package io.github.thethreedays.singboxclient.tunnel

import android.app.Service
import android.content.pm.ApplicationInfo
import android.util.Log
import io.github.thethreedays.singboxclient.core.LogRedactor
import io.github.thethreedays.singboxclient.core.PlatformBridge
import io.github.thethreedays.singboxclient.core.TunSpec

/**
 * 仅本地代理模式的平台回调。没有 TUN，所以不 protect 到 VPN，也不建立接口。
 * 核心如果仍要求打开 TUN，这里直接失败，避免悄悄改回全隧道。
 */
class ProxyBridge(
    private val service: Service,
) : PlatformBridge {
    override fun establish(spec: TunSpec): Int {
        error("仅本地代理模式不建立 TUN")
    }

    override fun protect(fd: Int): Boolean {
        // 没有虚拟网卡，出站套接字不会绕回隧道。返回成功，让核心继续拨号。
        return true
    }

    override fun requestStop() {
        service.stopSelf()
    }

    override fun onLog(line: String) = onCoreLog(level = 3, line = line)

    override fun onCoreLog(level: Int, line: String) {
        val cleaned = LogRedactor.redact(line)
        TunnelRuntime.onLog?.invoke(level, cleaned)
        val debuggable = (service.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (!debuggable) return
        Log.i(TAG, cleaned)
    }

    private companion object {
        const val TAG = "ProxyBridge"
    }
}
