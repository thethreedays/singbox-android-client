package io.github.thethreedays.singboxclient.subscription

import org.junit.Test
import java.util.Random

/**
 * 用固定种子喂随机字节。解析可以失败，不能把测试进程打崩。
 * 这不是 Jazzer，也没有覆盖率门槛。CI 没有模拟器，所以不跑仪器测试。
 */
class ParserFuzzTest {
    @Test
    fun randomInputDoesNotCrash() {
        val random = Random(42)
        repeat(40) { index ->
            val bytes = ByteArray(random.nextInt(160))
            random.nextBytes(bytes)
            val text = when (index % 4) {
                0 -> "vless://" + bytes.toString(Charsets.ISO_8859_1)
                1 -> "{" + bytes.toString(Charsets.ISO_8859_1)
                2 -> "proxies:\n" + bytes.toString(Charsets.ISO_8859_1)
                else -> bytes.toString(Charsets.ISO_8859_1)
            }
            try {
                SubscriptionTextParser.parse(text)
            } catch (error: Exception) {
                // 坏输入可以拒绝。Error 仍然会让测试失败。
            }
        }
    }
}
