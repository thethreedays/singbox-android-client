package io.github.thethreedays.singboxclient.core

import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 用用户密码加密整份配置，交给系统文件选择器保存。不上传、不进备份云。
 *
 * 密钥派生用 Argon2id：内存硬，比单独加迭代次数的 PBKDF2 更难被显卡批量试密码。
 * 参数写死在安全上限以内。解密时如果文件自己要求更大的内存或更多轮数，直接拒绝，
 * 避免一份恶意备份把手机的内存打满。
 *
 * 对称加密用平台自带的 AES-GCM。不把 Bouncy Castle 注册成默认 Provider，
 * 避免它盖过系统的 Conscrypt。Argon2 只调用它的类，不改全局。
 */
object BackupCrypto {
    const val MEMORY_KIB = 19 * 1024
    const val ITERATIONS = 2
    const val PARALLELISM = 1
    private const val VERSION: Byte = 1
    private const val KDF_ARGON2ID: Byte = 1
    private const val SALT_LEN = 16
    private const val NONCE_LEN = 12
    private const val KEY_LEN = 32
    private const val HEADER_LEN = 4 + 1 + 1 + 4 + 4 + 1 + SALT_LEN + NONCE_LEN
    private val MAGIC = byteArrayOf('H'.code.toByte(), 'X'.code.toByte(), 'B'.code.toByte(), 'K'.code.toByte())
    private val random = SecureRandom()

    class Rejected(message: String) : Exception(message)

    fun encrypt(password: CharArray, plaintext: ByteArray): ByteArray {
        checkPassword(password)
        val salt = ByteArray(SALT_LEN).also { random.nextBytes(it) }
        val nonce = ByteArray(NONCE_LEN).also { random.nextBytes(it) }
        val header = header(MEMORY_KIB, ITERATIONS, PARALLELISM, salt, nonce)
        val key = derive(password, salt, MEMORY_KIB, ITERATIONS, PARALLELISM)
        try {
            val body = aesGcm(Cipher.ENCRYPT_MODE, key, nonce, header, plaintext)
            return header + body
        } finally {
            key.fill(0)
            password.fill('\u0000')
        }
    }

    fun decrypt(password: CharArray, file: ByteArray): ByteArray {
        checkPassword(password)
        if (file.size < HEADER_LEN + 16) throw Rejected("备份文件太短")
        if (!file.copyOfRange(0, 4).contentEquals(MAGIC)) throw Rejected("不是航道的备份")
        if (file[4] != VERSION) throw Rejected("备份版本不认识")
        if (file[5] != KDF_ARGON2ID) throw Rejected("备份的密钥派生算法不认识")
        val memory = uint32(file, 6)
        val iterations = uint32(file, 10)
        val parallelism = file[14].toInt() and 0xff
        // 上限按我们自己写出的参数。更高的值只可能来自别人改过的文件。
        if (memory > MEMORY_KIB || memory < 8 * 1024) throw Rejected("备份要求的内存不在允许范围")
        if (iterations !in 1..ITERATIONS || parallelism !in 1..PARALLELISM) throw Rejected("备份要求的计算量不在允许范围")
        val salt = file.copyOfRange(15, 15 + SALT_LEN)
        val nonce = file.copyOfRange(31, 31 + NONCE_LEN)
        val header = file.copyOfRange(0, HEADER_LEN)
        val key = derive(password, salt, memory, iterations, parallelism)
        try {
            return aesGcm(Cipher.DECRYPT_MODE, key, nonce, header, file.copyOfRange(HEADER_LEN, file.size))
        } catch (_: AEADBadTagException) {
            throw Rejected("无法解密。密码不对，或文件已损坏")
        } finally {
            key.fill(0)
            password.fill('\u0000')
        }
    }

    private fun checkPassword(password: CharArray) {
        if (password.size < 8) throw Rejected("密码至少 8 位")
        if (password.size > 128) throw Rejected("密码过长")
    }

    private fun header(memory: Int, iterations: Int, parallelism: Int, salt: ByteArray, nonce: ByteArray): ByteArray {
        val buffer = ByteBuffer.allocate(HEADER_LEN)
        buffer.put(MAGIC)
        buffer.put(VERSION)
        buffer.put(KDF_ARGON2ID)
        buffer.putInt(memory)
        buffer.putInt(iterations)
        buffer.put(parallelism.toByte())
        buffer.put(salt)
        buffer.put(nonce)
        return buffer.array()
    }

    private fun derive(password: CharArray, salt: ByteArray, memoryKib: Int, iterations: Int, parallelism: Int): ByteArray {
        val parameters = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withSalt(salt)
            .withMemoryAsKB(memoryKib)
            .withIterations(iterations)
            .withParallelism(parallelism)
            .build()
        val generator = Argon2BytesGenerator()
        generator.init(parameters)
        val key = ByteArray(KEY_LEN)
        generator.generateBytes(password, key)
        return key
    }

    private fun aesGcm(mode: Int, key: ByteArray, nonce: ByteArray, aad: ByteArray, input: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD(aad)
        return cipher.doFinal(input)
    }

    private fun uint32(file: ByteArray, offset: Int): Int {
        return ((file[offset].toInt() and 0xff) shl 24) or
            ((file[offset + 1].toInt() and 0xff) shl 16) or
            ((file[offset + 2].toInt() and 0xff) shl 8) or
            (file[offset + 3].toInt() and 0xff)
    }
}
