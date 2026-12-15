package io.github.thethreedays.singboxclient.session

import io.github.thethreedays.singboxclient.storage.BlobNames
import io.github.thethreedays.singboxclient.storage.SecureBlobStore
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 面板令牌单独成一个密文文件。toString 不带 authData，避免它被拼进异常。
 * 密钥不要求用户认证：后台刷新不弹生物识别。锁屏保护的是界面，不是这块磁盘密钥，
 * 原因写在 [SecureBlobStore]。
 */
@Serializable
data class StoredPanel(
    val adapterId: String = "v2board",
    val baseUrl: String,
    val authData: String,
    val email: String = "",
) {
    override fun toString(): String = "StoredPanel"
}

class PanelRepository(
    private val store: SecureBlobStore,
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun load(): StoredPanel? {
        val bytes = store.read(BlobNames.PANEL) ?: return null
        return runCatching {
            json.decodeFromString(StoredPanel.serializer(), bytes.toString(Charsets.UTF_8))
        }.getOrNull()
    }

    suspend fun save(panel: StoredPanel) {
        val encoded = json.encodeToString(StoredPanel.serializer(), panel).toByteArray(Charsets.UTF_8)
        store.write(BlobNames.PANEL, encoded)
    }

    suspend fun clear() {
        store.delete(BlobNames.PANEL)
    }
}
