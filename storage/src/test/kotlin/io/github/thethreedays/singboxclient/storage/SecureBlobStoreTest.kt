package io.github.thethreedays.singboxclient.storage

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 34])
class SecureBlobStoreTest {
    @Test
    fun missingAndUnreadableAreDistinct() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = SecureBlobStore(context, MemoryCipher())
        assertTrue(store.readResult("missing.bin") is BlobRead.Missing)

        store.write("ok.bin", "hello".toByteArray())
        val ok = store.readResult("ok.bin")
        assertTrue(ok is BlobRead.Ok)
        assertArrayEquals("hello".toByteArray(), (ok as BlobRead.Ok).bytes)

        File(context.noBackupFilesDir, "bad.bin").writeBytes(byteArrayOf(1, 2, 3, 4))
        assertTrue(store.readResult("bad.bin") is BlobRead.Unreadable)
        assertTrue(File(context.noBackupFilesDir, "bad.bin").readBytes().contentEquals(byteArrayOf(1, 2, 3, 4)))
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
