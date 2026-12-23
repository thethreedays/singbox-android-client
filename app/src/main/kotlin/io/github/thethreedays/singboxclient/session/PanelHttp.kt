package io.github.thethreedays.singboxclient.session

import io.github.thethreedays.singboxclient.panel.PanelAccount
import io.github.thethreedays.singboxclient.panel.PanelLogin
import io.github.thethreedays.singboxclient.panel.PanelParseException
import io.github.thethreedays.singboxclient.panel.V2BoardPanel
import io.github.thethreedays.singboxclient.subscription.SubscriptionParseException
import io.github.thethreedays.singboxclient.subscription.SubscriptionUrl
import io.github.thethreedays.singboxclient.subscription.readLimited
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/**
 * 只跟 V2Board / Xboard 的两个公开接口说话。密码只出现在这一次 POST 的正文里，
 * 不进日志，也不写进异常信息。证书校验用系统默认，不安装自定义 TrustManager。
 */
class PanelHttp {
    suspend fun login(origin: String, email: String, password: String): PanelLogin = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("email", email)
            put("password", password)
        }.toString().toByteArray(Charsets.UTF_8)
        val response = exchange(
            url = origin + V2BoardPanel.LOGIN_PATH,
            method = "POST",
            authorization = null,
            body = body,
        )
        V2BoardPanel.parseLogin(response)
    }

    suspend fun account(origin: String, authData: String): PanelAccount = withContext(Dispatchers.IO) {
        val response = exchange(
            url = origin + V2BoardPanel.SUBSCRIBE_PATH,
            method = "GET",
            authorization = V2BoardPanel.authorizationHeader(authData),
            body = null,
        )
        V2BoardPanel.parseAccount(response)
    }

    private fun exchange(url: String, method: String, authorization: String?, body: ByteArray?): String {
        var current = url
        var redirects = 0
        while (redirects <= 3) {
            SubscriptionUrl.check(current)
            val connection = (URL(current).openConnection() as? HttpsURLConnection)
                ?: throw PanelParseException("只允许 HTTPS")
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 15_000
                connection.readTimeout = 20_000
                connection.requestMethod = method
                connection.setRequestProperty("Accept", "application/json")
                connection.setRequestProperty("User-Agent", "Hangxian/0.1")
                if (authorization != null) connection.setRequestProperty("Authorization", authorization)
                if (body != null) {
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.outputStream.use { it.write(body) }
                }
                val code = connection.responseCode
                if (code in 300..399) {
                    if (method.equals("POST", true)) {
                        throw PanelParseException("面板登录不允许重定向，请填写最终地址")
                    }
                    val location = connection.getHeaderField("Location")
                        ?: throw PanelParseException("重定向缺少地址")
                    val nextUrl = URL(URL(current), location)
                    val curUrl = URL(current)
                    val sameOrigin = curUrl.protocol.equals(nextUrl.protocol, true) &&
                        curUrl.host.equals(nextUrl.host, true) &&
                        (if (curUrl.port == -1) curUrl.defaultPort else curUrl.port) ==
                        (if (nextUrl.port == -1) nextUrl.defaultPort else nextUrl.port)
                    if (!sameOrigin && authorization != null) {
                        throw PanelParseException("面板接口拒绝跨源重定向")
                    }
                    current = nextUrl.toString()
                    redirects += 1
                    continue
                }
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val text = stream?.use { readLimited(it, 1 * 1024 * 1024) }?.toString(Charsets.UTF_8).orEmpty()
                if (code !in 200..299) throw PanelParseException(publicFailure(code))
                return text
            } finally {
                connection.disconnect()
            }
        }
        throw PanelParseException("重定向次数过多")
    }

    /** 不把响应正文交给界面。正文里可能有邮箱或令牌。 */
    private fun publicFailure(code: Int): String = when (code) {
        401, 403 -> "邮箱或密码不正确，或登录已过期"
        else -> "面板请求失败（$code）"
    }
}

object PanelUrls {
    fun origin(input: String): String {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) throw SubscriptionParseException("请填写面板地址")
        SubscriptionUrl.check(trimmed)
        val host = trimmed.substringAfter("://").substringBefore('/').substringBefore('?')
        if (host.contains('@')) throw SubscriptionParseException("面板地址不能带账号")
        return "https://$host"
    }
}
