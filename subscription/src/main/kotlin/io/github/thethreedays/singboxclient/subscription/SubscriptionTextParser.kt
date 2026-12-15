package io.github.thethreedays.singboxclient.subscription

import java.io.InputStream

/**
 * 订阅正文的一次性识别。
 * Base64 必须先整体解码（编码本身不按行对齐），解码后仍按行解析，不把中间字符串再复制成列表。
 * 只递归一次，避免一份坏数据来回解码。
 */
object SubscriptionTextParser {
    fun parse(text: String): ParseResult {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return ParseResult(emptyList(), 0)
        return parseDetected(trimmed, allowBase64 = true)
    }

    private fun parseDetected(text: String, allowBase64: Boolean): ParseResult {
        if (text.startsWith("{") || text.startsWith("[")) {
            return SingBoxJsonParser.parse(text)
        }
        if (ClashYamlParser.looksLike(text)) {
            return ClashYamlParser.parse(text)
        }
        if (text.contains("://")) {
            return ShareLinkParser.parseLines(text)
        }
        if (!allowBase64) return ParseResult(emptyList(), 1)
        val decoded = runCatching { decodeBase64Flexible(text).toString(Charsets.UTF_8) }.getOrNull()
            ?: return ParseResult(emptyList(), 1)
        if (!decoded.contains("://") && !decoded.trimStart().startsWith("{") && !ClashYamlParser.looksLike(decoded)) {
            return ParseResult(emptyList(), 1)
        }
        return parseDetected(decoded.trim(), allowBase64 = false)
    }
}

/** 读到上限就停。空间不超过 [maxBytes]，不会为了判断大小先把整个响应收进内存。 */
fun readLimited(input: InputStream, maxBytes: Int = io.github.thethreedays.singboxclient.core.CoreLimits.SUBSCRIPTION_MAX_BYTES): ByteArray {
    val buffer = ByteArray(8192)
    val output = ByteArrayOutputStreamBounded(maxBytes)
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        output.write(buffer, 0, read)
    }
    return output.toByteArray()
}

fun readLimitedUtf8(bytes: ByteArray): String = bytes.toString(Charsets.UTF_8)

private class ByteArrayOutputStreamBounded(
    private val maxBytes: Int,
) : java.io.ByteArrayOutputStream(minOf(maxBytes, 64 * 1024)) {
    override fun write(buffer: ByteArray, offset: Int, length: Int) {
        if (count + length > maxBytes) throw SubscriptionTooLargeException(maxBytes)
        super.write(buffer, offset, length)
    }
}
