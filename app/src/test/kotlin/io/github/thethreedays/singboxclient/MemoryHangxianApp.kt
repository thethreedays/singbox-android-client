package io.github.thethreedays.singboxclient

import io.github.thethreedays.singboxclient.storage.BlobCipher
import io.github.thethreedays.singboxclient.storage.BlobCiphers
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Robolectric 没有 AndroidKeyStore。测试进程改用内存 AES，避免把正式加密换成软件密钥。 */
class MemoryHangxianApp : HangxianApp() {
    override fun onCreate() {
        BlobCiphers.override = MemoryCipher()
        super.onCreate()
    }
}

internal class MemoryCipher : BlobCipher {
    private val key = SecretKeySpec(ByteArray(32) { 7 }, "AES")

    override fun encrypt(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val body = cipher.doFinal(plain)
        return byteArrayOf(1) + iv + body
    }

    override fun decrypt(blob: ByteArray): ByteArray {
        require(blob.size > 29 && blob[0] == 1.toByte())
        val iv = blob.copyOfRange(1, 13)
        val body = blob.copyOfRange(13, blob.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        return cipher.doFinal(body)
    }

    override fun deleteKey() = Unit
}
