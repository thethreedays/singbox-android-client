package io.github.thethreedays.singboxclient.core

import java.security.MessageDigest

/**
 * 规则集下载后的校验。SHA-256 是 32 字节，十六进制固定 64 位，比较是 O(1)。
 * 摘要不相等时逐位异或，避免比较函数在第一个不同字符就返回，让计时侧信道少漏一点。
 * 钉住的哈希对不上就拒绝新文件，调用方必须留着上一份已经验证过的文件。
 */
object RuleSetCheck {
    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val out = CharArray(digest.size * 2)
        val alphabet = "0123456789abcdef"
        for (index in digest.indices) {
            val value = digest[index].toInt() and 0xff
            out[index * 2] = alphabet[value ushr 4]
            out[index * 2 + 1] = alphabet[value and 0x0f]
        }
        return String(out)
    }

    fun decide(bytes: ByteArray, pin: String?): RuleSetVerdict {
        if (bytes.isEmpty()) return RuleSetVerdict.Rejected(sha256 = "", reason = "规则集是空的")
        if (bytes.size > CoreLimits.RULESET_MAX_BYTES) {
            return RuleSetVerdict.Rejected(sha256 = "", reason = "规则集超过大小上限")
        }
        val actual = sha256Hex(bytes)
        val expected = pin?.trim()?.lowercase().orEmpty()
        if (expected.isEmpty()) return RuleSetVerdict.Accepted(actual)
        if (!PIN.matches(expected)) {
            return RuleSetVerdict.Rejected(actual, "固定的 SHA-256 格式不对")
        }
        if (!constantTimeEquals(actual, expected)) {
            return RuleSetVerdict.Rejected(actual, "SHA-256 和固定值不一致，已保留旧文件")
        }
        return RuleSetVerdict.Accepted(actual)
    }

    private fun constantTimeEquals(left: String, right: String): Boolean {
        if (left.length != right.length) return false
        var diff = 0
        for (index in left.indices) {
            diff = diff or (left[index].code xor right[index].code)
        }
        return diff == 0
    }

    private val PIN = Regex("[0-9a-f]{64}")
}

sealed interface RuleSetVerdict {
    data class Accepted(val sha256: String) : RuleSetVerdict

    data class Rejected(val sha256: String, val reason: String) : RuleSetVerdict
}
