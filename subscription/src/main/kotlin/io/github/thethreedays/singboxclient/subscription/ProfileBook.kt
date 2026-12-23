package io.github.thethreedays.singboxclient.subscription

import io.github.thethreedays.singboxclient.core.LeakCheck
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

/**
 * 一份配置是订阅、节点、规则和隧道开关。应用锁、主题、语言和防泄漏端点是这台设备的，
 * 换配置时不跟着换，否则切到另一份配置会把锁关掉。
 *
 * 旧文件是单个 [ProfileSnapshot]。读到没有 profiles 字段时包成默认配置，并把当时的应用锁抬上来。
 */
@Serializable
data class StoredProfile(
    val id: String = "default",
    val name: String = "默认",
    val snapshot: ProfileSnapshot = ProfileSnapshot(),
)

@Serializable
data class ProfileBook(
    val activeId: String = "default",
    val profiles: List<StoredProfile> = listOf(StoredProfile()),
    val appLock: Boolean = false,
    val secureScreen: Boolean = true,
    val theme: String = "system",
    val language: String = "system",
    val powerSaver: Boolean = true,
    /** 到期提醒等非前台通知。VPN 运行时的前台通知不受这个开关影响。 */
    val notificationsEnabled: Boolean = true,
    val leakExitUrl: String = LeakCheck.DEFAULT_EXIT_URL,
    val leakStunHost: String = LeakCheck.DEFAULT_STUN_HOST,
    val leakStunPort: Int = LeakCheck.DEFAULT_STUN_PORT,
    /** 胁迫密码的盐和哈希。空表示没设。输对它会擦除，不会解锁。 */
    val duressSalt: String = "",
    val duressHash: String = "",
    /** 第一次打开的说明走过之后才是 true。跳过也算走过。 */
    val onboarded: Boolean = false,
    /** 开机自动连接和不可信网络自动连接都默认关闭。不读 Wi-Fi 名称。 */
    val autoConnectBoot: Boolean = false,
    val autoConnectUntrusted: Boolean = false,
) {
    val active: ProfileSnapshot
        get() = profiles.firstOrNull { it.id == activeId }?.snapshot
            ?: profiles.firstOrNull()?.snapshot
            ?: ProfileSnapshot()

    fun withActive(snapshot: ProfileSnapshot): ProfileBook {
        if (profiles.isEmpty()) {
            return copy(activeId = "default", profiles = listOf(StoredProfile(snapshot = snapshot)))
        }
        val id = profiles.firstOrNull { it.id == activeId }?.id ?: profiles.first().id
        return copy(activeId = id, profiles = profiles.map { if (it.id == id) it.copy(snapshot = snapshot) else it })
    }
}

object ProfileCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun encode(book: ProfileBook): String = json.encodeToString(ProfileBook.serializer(), book)

    fun decode(text: String): ProfileBook {
        val element = json.parseToJsonElement(text)
        val obj = element as? JsonObject ?: return ProfileBook()
        if ("profiles" in obj) return json.decodeFromJsonElement(ProfileBook.serializer(), obj)
        val snapshot = json.decodeFromJsonElement(ProfileSnapshot.serializer(), obj)
        return ProfileBook(
            appLock = snapshot.settings.appLock,
            profiles = listOf(StoredProfile(snapshot = snapshot)),
        )
    }
}
