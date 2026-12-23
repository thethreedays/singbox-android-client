package io.github.thethreedays.singboxclient.session

import io.github.thethreedays.singboxclient.storage.BlobNames
import io.github.thethreedays.singboxclient.storage.BlobRead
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

    /** 启动时读失败就锁住写入，避免把还能抢救的密文盖成空配置。 */
    @Volatile
    var unreadable: Boolean = false
        private set

    suspend fun load(): ProfileBook = mutex.withLock { readUnlocked() }

    suspend fun update(block: (ProfileBook) -> ProfileBook): ProfileBook = mutex.withLock {
        if (unreadable) error("本地配置无法解密")
        val next = block(readUnlocked())
        if (unreadable) error("本地配置无法解密")
        store.write(BlobNames.PROFILE, ProfileCodec.encode(next).toByteArray(Charsets.UTF_8))
        next
    }

    private suspend fun readUnlocked(): ProfileBook {
        return when (val result = store.readResult(BlobNames.PROFILE)) {
            BlobRead.Missing -> ProfileBook()
            is BlobRead.Unreadable -> {
                unreadable = true
                ProfileBook()
            }
            is BlobRead.Ok -> {
                val decoded = runCatching { ProfileCodec.decode(result.bytes.toString(Charsets.UTF_8)) }
                decoded.getOrElse {
                    unreadable = true
                    ProfileBook()
                }
            }
        }
    }
}
