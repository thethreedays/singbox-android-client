package io.github.thethreedays.singboxclient.storage

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object BlobNames {
    const val PROFILE = "profile.bin"
    const val ACTIVE_CONFIG = "active-config.bin"
    /** 面板令牌。和配置分开，生成 sing-box JSON 时碰不到它。 */
    const val PANEL = "panel.bin"
    /** 按天流量。和配置分开，备份不带它。 */
    const val TRAFFIC = "traffic.bin"
}

/**
 * 订阅和生成出的 sing-box 配置都含有节点密钥，只能以密文落盘。
 *
 * 一把 Android Keystore 里的 AES-256-GCM 密钥加密所有敏感文件。
 * 密钥不可导出，应用卸载即消失。不要求用户认证：否则锁屏或重启后，
 * “始终开启的 VPN” 无法自己把配置解密出来。
 *
 * 文件放在 noBackupFilesDir。自动备份即使被系统打开，也拿不到这些字节。
 * 先写临时文件再改名，避免写到一半崩溃留下半截密文。
 */
class SecureBlobStore(
    context: Context,
    private val cipher: BlobCipher = BlobCiphers.create(),
) {
    private val directory = context.noBackupFilesDir

    suspend fun write(name: String, plain: ByteArray) = withContext(Dispatchers.IO) {
        val encrypted = cipher.encrypt(plain)
        val target = File(directory, name)
        val temporary = File(directory, "$name.tmp")
        java.io.FileOutputStream(temporary).use { out ->
            out.write(encrypted)
            out.fd.sync()
        }
        if (!temporary.renameTo(target)) {
            java.io.FileOutputStream(target).use { out ->
                out.write(encrypted)
                out.fd.sync()
            }
            temporary.delete()
        }
    }

    suspend fun wipe() = withContext(Dispatchers.IO) {
        directory.listFiles()?.forEach { file ->
            file.deleteRecursively()
        }
        cipher.deleteKey()
    }

    suspend fun delete(name: String) = withContext(Dispatchers.IO) {
        File(directory, name).delete()
        File(directory, "$name.tmp").delete()
    }

    suspend fun read(name: String): ByteArray? = when (val result = readResult(name)) {
        BlobRead.Missing, is BlobRead.Unreadable -> null
        is BlobRead.Ok -> result.bytes
    }

    /**
     * 缺文件和读失败要分开。读失败时密文还在，调用方不能把它当成新安装去覆盖。
     */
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

/** 正式包始终走 Keystore。Robolectric 没有 AndroidKeyStore，测试可以换成内存实现。 */
object BlobCiphers {
    @Volatile
    var override: BlobCipher? = null

    fun create(): BlobCipher = override ?: KeystoreCipher()
}

internal class KeystoreCipher : BlobCipher {
    override fun deleteKey() {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        keyStore.deleteEntry(ALIAS)
    }

    override fun encrypt(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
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
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(body)
    }

    private fun secretKey(): SecretKey = synchronized(KeystoreCipher::class.java) {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .setUserAuthenticationRequired(false)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "hangxian.profile.v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val VERSION: Byte = 1
        const val GCM_IV_BYTES = 12
        const val GCM_TAG_BYTES = 16
        const val GCM_TAG_BITS = 128
    }
}
