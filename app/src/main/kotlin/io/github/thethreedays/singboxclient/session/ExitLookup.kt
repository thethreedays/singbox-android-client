package io.github.thethreedays.singboxclient.session

import io.github.thethreedays.singboxclient.core.EngineStatus
import io.github.thethreedays.singboxclient.core.LeakCheck
import io.github.thethreedays.singboxclient.subscription.SubscriptionUrl
import io.github.thethreedays.singboxclient.subscription.readLimited
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/**
 * 出口查询只在用户点按钮、并且隧道已经连上时发出。
 * 没连上就去问，等于把本机地址交给检测站。
 */
object ExitLookup {
    fun allowed(status: EngineStatus): Boolean = status == EngineStatus.Started

    fun describe(body: String): String? {
        val ip = LeakCheck.parseTraceIp(body) ?: return null
        val loc = LeakCheck.parseTraceLoc(body)
        return if (loc == null) ip else "$ip · $loc"
    }

    fun fetch(url: String): String? {
        if (!LeakCheck.exitUrlAllowed(url)) return null
        SubscriptionUrl.check(url)
        val connection = (URL(url).openConnection() as? HttpsURLConnection) ?: return null
        return try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 8_000
            connection.readTimeout = 8_000
            connection.setRequestProperty("Accept", "text/plain")
            connection.setRequestProperty("User-Agent", "Hangxian/0.1")
            if (connection.responseCode != 200) return null
            val body = connection.inputStream.use { readLimited(it, 64 * 1024) }.toString(Charsets.UTF_8)
            describe(body)
        } finally {
            connection.disconnect()
        }
    }
}
