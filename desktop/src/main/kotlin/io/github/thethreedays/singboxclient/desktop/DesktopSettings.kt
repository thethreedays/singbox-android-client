package io.github.thethreedays.singboxclient.desktop

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 只属于这台 Windows 电脑的开关。不写进 Android 配置册，避免两边互相覆盖。 */
@Serializable
data class DesktopSettings(
    /** tun 是默认：全隧道。system-proxy 只给不能提权的场景，拦不住不走系统代理的程序。 */
    val captureMode: String = CAPTURE_TUN,
    val lockSalt: String = "",
    val lockHash: String = "",
    val closeToTray: Boolean = true,
) {
    companion object {
        const val CAPTURE_TUN = "tun"
        const val CAPTURE_PROXY = "system-proxy"
        val MODES = setOf(CAPTURE_TUN, CAPTURE_PROXY)
    }
}

object DesktopSettingsCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    fun encode(settings: DesktopSettings): String = json.encodeToString(DesktopSettings.serializer(), settings)
    fun decode(text: String): DesktopSettings = json.decodeFromString(DesktopSettings.serializer(), text)
}
