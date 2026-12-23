package io.github.thethreedays.singboxclient.desktop

import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg
import java.io.File

/**
 * Windows 上和 Android 系统能力对应的几件事：管理员、系统代理、开机启动、核心路径。
 * 注册表只动当前用户，避免为了系统代理去改整台机器。
 */
object WindowsHost {
    const val RUN_VALUE = "Hangxian"
    private const val INTERNET = "Software\\Microsoft\\Windows\\CurrentVersion\\Internet Settings"
    private const val RUN = "Software\\Microsoft\\Windows\\CurrentVersion\\Run"

    fun isWindows(): Boolean = DesktopCiphers.isWindows()

    fun isAdministrator(): Boolean {
        if (!isWindows()) return false
        return try {
            val process = ProcessBuilder("net", "session").redirectErrorStream(true).start()
            process.waitFor() == 0
        } catch (_: Exception) {
            false
        }
    }

    fun findCore(): File? {
        val named = System.getenv("HANGXIAN_SINGBOX")
        if (!named.isNullOrBlank()) {
            val file = File(named)
            if (file.isFile) return file
        }
        val exeName = if (isWindows()) "sing-box.exe" else "sing-box"
        val candidates = listOf(
            File(DesktopPaths.dataDir(), "core/$exeName"),
            File(System.getProperty("user.dir"), "core/$exeName"),
            File(System.getProperty("user.dir"), "desktop/core/$exeName"),
            File(jarDir(), "core/$exeName"),
            File(jarDir(), exeName),
        )
        candidates.firstOrNull { it.isFile }?.let { return it }
        val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        return path.map { File(it, exeName) }.firstOrNull { it.isFile }
    }

    fun setAutostart(enabled: Boolean, command: String) {
        if (!isWindows()) return
        if (enabled) {
            Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, RUN, RUN_VALUE, command)
        } else if (Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, RUN, RUN_VALUE)) {
            Advapi32Util.registryDeleteValue(WinReg.HKEY_CURRENT_USER, RUN, RUN_VALUE)
        }
    }

    fun autostartEnabled(): Boolean {
        if (!isWindows()) return false
        return Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, RUN, RUN_VALUE)
    }

    fun applySystemProxy(enabled: Boolean, port: Int) {
        if (!isWindows()) return
        if (enabled) {
            Advapi32Util.registrySetIntValue(WinReg.HKEY_CURRENT_USER, INTERNET, "ProxyEnable", 1)
            Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, INTERNET, "ProxyServer", "127.0.0.1:$port")
            Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, INTERNET, "ProxyOverride", "localhost;127.*;<local>")
        } else {
            Advapi32Util.registrySetIntValue(WinReg.HKEY_CURRENT_USER, INTERNET, "ProxyEnable", 0)
        }
        refreshInternet()
    }

    private fun refreshInternet() {
        // WinINet 要收到设置变更，已经打开的浏览器才会改走代理。
        runCatching {
            ProcessBuilder(
                "rundll32.exe",
                "wininet.dll,InternetSetOptionW",
            ).start()
        }
        runCatching {
            ProcessBuilder(
                "powershell",
                "-NoProfile",
                "-Command",
                "Add-Type -Namespace W -Name I -MemberDefinition '[DllImport(\"wininet.dll\")] public static extern bool InternetSetOption(IntPtr h, int o, IntPtr b, int l);'; [W.I]::InternetSetOption([IntPtr]::Zero, 39, [IntPtr]::Zero, 0) | Out-Null; [W.I]::InternetSetOption([IntPtr]::Zero, 37, [IntPtr]::Zero, 0) | Out-Null",
            ).start()
        }
    }

    private fun jarDir(): File {
        val url = WindowsHost::class.java.protectionDomain.codeSource?.location ?: return File(".")
        val file = File(url.toURI())
        return if (file.isFile) file.parentFile else file
    }
}
