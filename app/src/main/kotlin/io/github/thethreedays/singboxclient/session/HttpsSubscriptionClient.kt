package io.github.thethreedays.singboxclient.session

import io.github.thethreedays.singboxclient.core.CoreLimits
import io.github.thethreedays.singboxclient.subscription.ConditionalRequest
import io.github.thethreedays.singboxclient.subscription.SubscriptionParseException
import io.github.thethreedays.singboxclient.subscription.SubscriptionUrl
import io.github.thethreedays.singboxclient.subscription.SubscriptionUsage
import io.github.thethreedays.singboxclient.subscription.SubscriptionUserinfo
import io.github.thethreedays.singboxclient.subscription.readLimited
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URL
import javax.net.ssl.HttpsURLConnection

sealed interface FetchResult {
    data object NotModified : FetchResult

    data class Updated(
        val body: String,
        val etag: String?,
        val lastModified: String?,
        val usage: SubscriptionUsage? = null,
    ) : FetchResult
}

/**
 * 订阅下载。只接受 HTTPS，跟随重定向时每一跳都再检查一次协议。
 * 不安装自定义 TrustManager，证书校验保持系统默认。
 * 正文按字节上限读取，避免一份异常响应对内存是 O(响应) 无上限。
 */
class HttpsSubscriptionClient {
    suspend fun fetch(url: String, etag: String?, lastModified: String?): FetchResult =
        withContext(Dispatchers.IO) {
            SubscriptionUrl.check(url)
            var current = url
            var redirects = 0
            while (redirects <= MAX_REDIRECTS) {
                val connection = (URL(current).openConnection() as? HttpsURLConnection)
                    ?: throw SubscriptionParseException("只允许 HTTPS 订阅")
                try {
                    connection.instanceFollowRedirects = false
                    connection.connectTimeout = 15_000
                    connection.readTimeout = 20_000
                    connection.requestMethod = "GET"
                    connection.setRequestProperty("Accept", "*/*")
                    connection.setRequestProperty("User-Agent", "Hangxian/0.1")
                    for ((name, value) in ConditionalRequest.headers(etag, lastModified)) {
                        connection.setRequestProperty(name, value)
                    }
                    val code = connection.responseCode
                    if (code in 300..399) {
                        val location = connection.getHeaderField("Location")
                            ?: throw SubscriptionParseException("重定向缺少地址")
                        val next = URL(URL(current), location).toString()
                        SubscriptionUrl.check(next)
                        current = next
                        redirects += 1
                        continue
                    }
                    if (ConditionalRequest.isNotModified(code)) return@withContext FetchResult.NotModified
                    if (code != 200) throw SubscriptionParseException("订阅服务器返回 $code")
                    val body = connection.inputStream.use { readLimited(it) }.toString(Charsets.UTF_8)
                    return@withContext FetchResult.Updated(
                        body = body,
                        etag = connection.getHeaderField("ETag"),
                        lastModified = connection.getHeaderField("Last-Modified"),
                        usage = SubscriptionUserinfo.parse(connection.getHeaderField("Subscription-Userinfo")),
                    )
                } finally {
                    connection.disconnect()
                }
            }
            throw SubscriptionParseException("重定向次数过多")
        }

    /** 规则集是二进制，不能按字符串读。上限单独给定，和订阅正文的上限不是同一个数。 */
    suspend fun fetchBytes(url: String, maxBytes: Int = CoreLimits.RULESET_MAX_BYTES): ByteArray =
        withContext(Dispatchers.IO) {
            SubscriptionUrl.check(url)
            var current = url
            var redirects = 0
            while (redirects <= MAX_REDIRECTS) {
                val connection = (URL(current).openConnection() as? HttpsURLConnection)
                    ?: throw SubscriptionParseException("只允许 HTTPS")
                try {
                    connection.instanceFollowRedirects = false
                    connection.connectTimeout = 15_000
                    connection.readTimeout = 20_000
                    connection.requestMethod = "GET"
                    connection.setRequestProperty("User-Agent", "Hangxian/0.1")
                    val code = connection.responseCode
                    if (code in 300..399) {
                        val location = connection.getHeaderField("Location")
                            ?: throw SubscriptionParseException("重定向缺少地址")
                        val next = URL(URL(current), location).toString()
                        SubscriptionUrl.check(next)
                        current = next
                        redirects += 1
                        continue
                    }
                    if (code != 200) throw SubscriptionParseException("规则集服务器返回 $code")
                    return@withContext connection.inputStream.use { readLimited(it, maxBytes) }
                } finally {
                    connection.disconnect()
                }
            }
            throw SubscriptionParseException("重定向次数过多")
        }

    private companion object {
        const val MAX_REDIRECTS = 3
    }
}
