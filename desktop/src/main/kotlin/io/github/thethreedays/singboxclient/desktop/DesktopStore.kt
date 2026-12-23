package io.github.thethreedays.singboxclient.desktop

import com.sun.jna.platform.win32.Crypt32Util
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

object BlobNames {
    const val PROFILE = "profile.bin"
    const val ACTIVE_CONFIG = "active-config.bin"
    const val PANEL = "panel.bin"
    const val TRAFFIC = "traffic.bin"
    const val DESKTOP = "desktop.bin"
}

sealed class BlobRead {
    data object Missing : BlobRead()
    class Ok(val bytes: ByteArray) : BlobRead()
    data class Unreadable(val reason: String) : BlobRead()
}

interface BlobCipher {
    fun encrypt(plain: ByteArray): ByteArray
    fun decrypt(blob: ByteArray): ByteArray
    fun deleteKey()
}

/**
 * 订阅和配置用 AES-256-GCM。Windows 上数据密钥再经 DPAPI 包一层，换用户或拷走磁盘都解不开。
 * 不要求每次解锁：开机自启和托盘重连也要能读配置。应用锁只挡界面。
 */
class DesktopBlobStore(
    private val directory: File = DesktopPaths.dataDir(),
    private val cipher: BlobCipher = DesktopCiphers.create(directory),
) {
    suspend fun write(name: String, plain: ByteArray) = withContext(Dispatchers.IO) {
        val encrypted = cipher.encrypt(plain)
        val target = File(directory, name)
        val temporary = File(directory, "$name.tmp")
        temporary.writeBytes(encrypted)
        if (!temporary.renameTo(target)) {
            target.writeBytes(encrypted)
            temporary.delete()
        }
    }

    suspend fun wipe() = withContext(Dispatchers.IO) {
        directory.listFiles()?.forEach { file ->
            if (file.isDirectory) file.listFiles()?.forEach { it.delete() }
            file.delete()
        }
        cipher.deleteKey()
        directory.mkdirs()
    }

    suspend fun delete(name: String) = withContext(Dispatchers.IO) {
        File(directory, name).delete()
        File(directory, "$name.tmp").delete()
    }

    suspend fun read(name: String): ByteArray? = when (val result = readResult(name)) {
        BlobRead.Missing, is BlobRead.Unreadable -> null
        is BlobRead.Ok -> result.bytes
    }

    suspend fun readResult(name: String): BlobRead = withContext(Dispatchers.IO) {
        val file = File(directory, name)
        if (!file.exists()) return@withContext BlobRead.Missing
        try {
            BlobRead.Ok(cipher.decrypt(file.readBytes()))
        } catch (_: Exception) {
            BlobRead.Unreadable("密文无法解密")
        }
    }
}

object DesktopCiphers {
    fun create(directory: File): BlobCipher {
        return if (isWindows()) WindowsDpapiCipher(directory) else FileKeyCipher(directory)
    }

    fun isWindows(): Boolean = System.getProperty("os.name").orEmpty().contains("Windows", ignoreCase = true)
}

internal class AesGcmCipher(private val key: ByteArray) : BlobCipher {
    override fun deleteKey() {
        key.fill(0)
    }

    override fun encrypt(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        val iv = cipher.iv
        val body = cipher.doFinal(plain)
        val out = ByteArray(1 + iv.size + body.size)
        out[0] = VERSION
        iv.copyInto(out, destinationOffset = 1)
        body.copyInto(out, destinationOffset = 1 + iv.size)
        return out
    }

    override fun decrypt(blob: ByteArray): ByteArray {
        require(blob.size > 1 + GCM_IV_BYTES + GCM_TAG_BYTES && blob[0] == VERSION) { "密文无法识别" }
        val iv = blob.copyOfRange(1, 1 + GCM_IV_BYTES)
        val body = blob.copyOfRange(1 + GCM_IV_BYTES, blob.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(body)
    }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val VERSION: Byte = 1
        const val GCM_IV_BYTES = 12
        const val GCM_TAG_BYTES = 16
        const val GCM_TAG_BITS = 128
    }
}

/** 测试和非 Windows 开发机用。密钥文件权限收成仅当前用户可读写。 */
internal class FileKeyCipher(directory: File) : BlobCipher {
    private val keyFile = File(directory, "store.key")
    private val inner = AesGcmCipher(loadOrCreate())

    override fun encrypt(plain: ByteArray): ByteArray = inner.encrypt(plain)
    override fun decrypt(blob: ByteArray): ByteArray = inner.decrypt(blob)
    override fun deleteKey() {
        inner.deleteKey()
        keyFile.delete()
    }

    private fun loadOrCreate(): ByteArray {
        if (keyFile.isFile && keyFile.length() == 32L) return keyFile.readBytes()
        val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
        keyFile.writeBytes(key)
        restrict(keyFile)
        return key
    }
}

internal class WindowsDpapiCipher(directory: File) : BlobCipher {
    private val keyFile = File(directory, "store.key.dpapi")
    private val inner = AesGcmCipher(loadOrCreate())

    override fun encrypt(plain: ByteArray): ByteArray = inner.encrypt(plain)
    override fun decrypt(blob: ByteArray): ByteArray = inner.decrypt(blob)
    override fun deleteKey() {
        inner.deleteKey()
        keyFile.delete()
    }

    private fun loadOrCreate(): ByteArray {
        if (keyFile.isFile) {
            return Crypt32Util.cryptUnprotectData(keyFile.readBytes())
        }
        val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
        keyFile.writeBytes(Crypt32Util.cryptProtectData(key))
        return key
    }
}

internal fun restrict(file: File) {
    runCatching {
        Files.setPosixFilePermissions(
            file.toPath(),
            setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
        )
    }
}
