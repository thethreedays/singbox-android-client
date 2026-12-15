package io.github.thethreedays.singboxclient.session

import io.github.thethreedays.singboxclient.storage.BlobNames
import io.github.thethreedays.singboxclient.storage.SecureBlobStore
import io.github.thethreedays.singboxclient.subscription.ProfileBook
import io.github.thethreedays.singboxclient.subscription.ProfileCodec
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 配置册的读写。加密在 [SecureBlobStore]，JSON 形状在 [ProfileCodec]。
 * Mutex 不可重入，所以更新时不要再调用 [load]，避免自己把自己锁死。
 */
class ProfileRepository(
    private val store: SecureBlobStore,
) {
    private val mutex = Mutex()

    suspend fun load(): ProfileBook = mutex.withLock { readUnlocked() }

    suspend fun update(block: (ProfileBook) -> ProfileBook): ProfileBook = mutex.withLock {
        val next = block(readUnlocked())
        store.write(BlobNames.PROFILE, ProfileCodec.encode(next).toByteArray(Charsets.UTF_8))
        next
    }

    private suspend fun readUnlocked(): ProfileBook {
        val bytes = store.read(BlobNames.PROFILE) ?: return ProfileBook()
        return runCatching { ProfileCodec.decode(bytes.toString(Charsets.UTF_8)) }.getOrDefault(ProfileBook())
    }
}
