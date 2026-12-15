package io.github.thethreedays.singboxclient.session

import io.github.thethreedays.singboxclient.storage.BlobNames
import io.github.thethreedays.singboxclient.storage.SecureBlobStore
import io.github.thethreedays.singboxclient.subscription.ProfileSnapshot
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json

/**
 * 配置快照的读写。加密在 [SecureBlobStore]，这里只负责 JSON。
 * Mutex 不可重入，所以更新时不要再调用 [load]，避免自己把自己锁死。
 */
class ProfileRepository(
    private val store: SecureBlobStore,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val mutex = Mutex()

    suspend fun load(): ProfileSnapshot = mutex.withLock { readUnlocked() }

    suspend fun update(block: (ProfileSnapshot) -> ProfileSnapshot): ProfileSnapshot = mutex.withLock {
        val next = block(readUnlocked())
        val encoded = json.encodeToString(ProfileSnapshot.serializer(), next).toByteArray(Charsets.UTF_8)
        store.write(BlobNames.PROFILE, encoded)
        next
    }

    private suspend fun readUnlocked(): ProfileSnapshot {
        val bytes = store.read(BlobNames.PROFILE) ?: return ProfileSnapshot()
        return runCatching {
            json.decodeFromString(ProfileSnapshot.serializer(), bytes.toString(Charsets.UTF_8))
        }.getOrDefault(ProfileSnapshot())
    }
}
