package io.github.thethreedays.singboxclient.core

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * 胁迫密码。输对之后擦掉订阅和密钥，而不是解锁。
 * 用 PBKDF2-HMAC-SHA256，迭代固定，避免调用方传入巨大迭代把界面卡死。
 * 比较哈希用固定时间，避免用响应快慢猜对了哪一位。
 */
object DuressPin {
    const val ITERATIONS = 120_000
    private const val KEY_BITS = 256

    fun acceptable(pin: String): Boolean = pin.length in 6..12 && pin.all { it.isDigit() }

    fun newSalt(): ByteArray = ByteArray(16).also { SecureRandom().nextBytes(it) }

    fun hash(pin: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin, salt, ITERATIONS, KEY_BITS)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    fun matches(pin: CharArray, salt: ByteArray, expected: ByteArray): Boolean {
        val actual = hash(pin, salt)
        return MessageDigest.isEqual(actual, expected)
    }
}
