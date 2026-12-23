package io.github.thethreedays.singboxclient.subscription

import java.net.URI

/**
 * 延迟探测只接受 HTTPS。明文 HTTP 会把探测目标暴露在路径上，所以直接拒绝。
 */
object LatencyEndpoint {
    const val GOOGLE = "https://www.gstatic.com/generate_204"
    const val CLOUDFLARE = "https://cp.cloudflare.com/generate_204"
    const val APPLE = "https://captive.apple.com/hotspot-detect.html"
    val PRESETS = listOf(GOOGLE, CLOUDFLARE, APPLE)

    fun normalize(url: String?): String {
        val trimmed = url?.trim().orEmpty()
        return if (allowed(trimmed)) trimmed else GOOGLE
    }

    fun allowed(url: String): Boolean {
        val trimmed = url.trim()
        if (!trimmed.startsWith("https://")) return false
        if (trimmed.length !in 12..200) return false
        if (trimmed.any { it.isWhitespace() || it == '@' }) return false
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
        if (uri.scheme != "https") return false
        val host = uri.host?.trim()?.removePrefix("[")?.removeSuffix("]") ?: return false
        if (host.isBlank() || host.equals("localhost", ignoreCase = true) || host == "127.0.0.1" || host == "::1") return false
        return uri.userInfo == null
    }
}
