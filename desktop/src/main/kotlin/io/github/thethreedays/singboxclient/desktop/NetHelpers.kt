package io.github.thethreedays.singboxclient.desktop

import io.github.thethreedays.singboxclient.core.CoreLimits
import io.github.thethreedays.singboxclient.core.EngineStatus
import io.github.thethreedays.singboxclient.core.LeakCheck
import io.github.thethreedays.singboxclient.core.LogLevel
import io.github.thethreedays.singboxclient.core.LogRecord
import io.github.thethreedays.singboxclient.core.LogRedactor
import io.github.thethreedays.singboxclient.core.LogRing
import io.github.thethreedays.singboxclient.core.TrafficLedger
import io.github.thethreedays.singboxclient.panel.PanelAccount
import io.github.thethreedays.singboxclient.panel.PanelLogin
import io.github.thethreedays.singboxclient.panel.PanelParseException
import io.github.thethreedays.singboxclient.panel.V2BoardPanel
import io.github.thethreedays.singboxclient.subscription.ConditionalRequest
import io.github.thethreedays.singboxclient.subscription.FetchPolicy
import io.github.thethreedays.singboxclient.subscription.ProfileBook
import io.github.thethreedays.singboxclient.subscription.ProfileCodec
import io.github.thethreedays.singboxclient.subscription.SubscriptionParseException
import io.github.thethreedays.singboxclient.subscription.SubscriptionUrl
import io.github.thethreedays.singboxclient.subscription.SubscriptionUsage
import io.github.thethreedays.singboxclient.subscription.SubscriptionUserinfo
import io.github.thethreedays.singboxclient.subscription.readLimited
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Proxy
import java.net.Socket
import java.net.URL
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicReference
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

class HttpsSubscriptionClient {
    suspend fun fetch(
        url: String,
        etag: String?,
        lastModified: String?,
        userAgent: String = FetchPolicy.userAgent(FetchPolicy.UA_DEFAULT),
        proxyPort: Int? = null,
    ): FetchResult = withContext(Dispatchers.IO) {
        SubscriptionUrl.check(url)
        var current = url
        var redirects = 0
        while (redirects <= 3) {
            val connection = open(current, proxyPort)
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 15_000
                connection.readTimeout = 20_000
                connection.requestMethod = "GET"
                connection.setRequestProperty("Accept", "*/*")
                connection.setRequestProperty("User-Agent", userAgent)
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

    suspend fun fetchBytes(url: String, maxBytes: Int = CoreLimits.RULESET_MAX_BYTES): ByteArray =
        withContext(Dispatchers.IO) {
            SubscriptionUrl.check(url)
            var current = url
            var redirects = 0
            while (redirects <= 3) {
                val connection = open(current, null)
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
                        current = URL(URL(current), location).toString()
                        SubscriptionUrl.check(current)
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

    fun proxyReachable(port: Int = FetchPolicy.LOCAL_PROXY_PORT): Boolean = try {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(FetchPolicy.LOCAL_PROXY_HOST, port), 400)
            true
        }
    } catch (_: Exception) {
        false
    }

    private fun open(url: String, proxyPort: Int?): HttpsURLConnection {
        val target = URL(url)
        val connection = if (proxyPort == null) target.openConnection()
        else target.openConnection(Proxy(Proxy.Type.HTTP, InetSocketAddress(FetchPolicy.LOCAL_PROXY_HOST, proxyPort)))
        return connection as? HttpsURLConnection ?: throw SubscriptionParseException("只允许 HTTPS 订阅")
    }
}

class PanelHttp {
    suspend fun login(origin: String, email: String, password: String): PanelLogin = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("email", email)
            put("password", password)
        }.toString().toByteArray(Charsets.UTF_8)
        V2BoardPanel.parseLogin(exchange(origin + V2BoardPanel.LOGIN_PATH, "POST", null, body))
    }

    suspend fun account(origin: String, authData: String): PanelAccount = withContext(Dispatchers.IO) {
        V2BoardPanel.parseAccount(
            exchange(origin + V2BoardPanel.SUBSCRIBE_PATH, "GET", V2BoardPanel.authorizationHeader(authData), null),
        )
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
                    val location = connection.getHeaderField("Location") ?: throw PanelParseException("重定向缺少地址")
                    current = URL(URL(current), location).toString()
                    redirects += 1
                    continue
                }
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val text = stream?.use { readLimited(it, 1 * 1024 * 1024) }?.toString(Charsets.UTF_8).orEmpty()
                if (code !in 200..299) throw PanelParseException(if (code == 401 || code == 403) "邮箱或密码不正确，或登录已过期" else "面板请求失败（$code）")
                return text
            } finally {
                connection.disconnect()
            }
        }
        throw PanelParseException("重定向次数过多")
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

class ProfileRepository(private val store: DesktopBlobStore) {
    private val mutex = Mutex()
    @Volatile var unreadable: Boolean = false
        private set

    suspend fun load(): ProfileBook = mutex.withLock { readUnlocked() }

    suspend fun update(block: (ProfileBook) -> ProfileBook): ProfileBook = mutex.withLock {
        if (unreadable) error("本地配置无法解密")
        val next = block(readUnlocked())
        if (unreadable) error("本地配置无法解密")
        store.write(BlobNames.PROFILE, ProfileCodec.encode(next).toByteArray(Charsets.UTF_8))
        next
    }

    private suspend fun readUnlocked(): ProfileBook = when (val result = store.readResult(BlobNames.PROFILE)) {
        BlobRead.Missing -> ProfileBook()
        is BlobRead.Unreadable -> {
            unreadable = true
            ProfileBook()
        }
        is BlobRead.Ok -> runCatching { ProfileCodec.decode(result.bytes.toString(Charsets.UTF_8)) }.getOrElse {
            unreadable = true
            ProfileBook()
        }
    }
}

@Serializable
data class StoredPanel(
    val adapterId: String = "v2board",
    val baseUrl: String,
    val authData: String,
    val email: String = "",
) {
    override fun toString(): String = "StoredPanel"
}

class PanelRepository(private val store: DesktopBlobStore) {
    private val json = Json { ignoreUnknownKeys = true }
    suspend fun load(): StoredPanel? {
        val bytes = store.read(BlobNames.PANEL) ?: return null
        return runCatching { json.decodeFromString(StoredPanel.serializer(), bytes.toString(Charsets.UTF_8)) }.getOrNull()
    }
    suspend fun save(panel: StoredPanel) {
        store.write(BlobNames.PANEL, json.encodeToString(StoredPanel.serializer(), panel).toByteArray())
    }
    suspend fun clear() = store.delete(BlobNames.PANEL)
}

class LogHub(capacity: Int) {
    private val ring = LogRing(capacity)
    private val secrets = AtomicReference<List<String>>(emptyList())
    private val revisions = MutableStateFlow(0)
    val revision: StateFlow<Int> = revisions
    fun setSecrets(values: Collection<String>) { secrets.set(values.toList()) }
    fun post(level: LogLevel, source: String, message: String) {
        ring.append(System.currentTimeMillis(), level, source, LogRedactor.redact(message, secrets.get()))
        revisions.value = revisions.value + 1
    }
    fun snapshot(): List<LogRecord> = ring.snapshot()
    fun clear() { ring.clear(); revisions.value = revisions.value + 1 }
    fun export(minimum: LogLevel, query: String): String = LogRedactor.redact(ring.export(minimum, query), secrets.get())
}

class RuleSetFiles(private val directory: File = DesktopPaths.rulesDir()) {
    fun file(name: String): File = File(directory, name)
    suspend fun write(name: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
        require(!name.contains('/') && !name.contains("..")) { "规则集文件名不合法" }
        val target = file(name)
        val temporary = File(directory, "$name.tmp")
        temporary.writeBytes(bytes)
        if (!temporary.renameTo(target)) {
            target.writeBytes(bytes)
            temporary.delete()
        }
    }
    fun clear() { directory.listFiles()?.forEach { it.delete() } }
    fun delete(name: String?) {
        if (name.isNullOrBlank()) return
        file(name).delete()
        File(directory, "$name.tmp").delete()
    }
}

class TrafficHistory(private val store: DesktopBlobStore) {
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()
    private var days = emptyMap<Long, Map<String, TrafficLedger.Counter>>()
    private var loaded = false
    private var lastWriteMs = 0L
    private val summaries = MutableStateFlow<List<Pair<Long, Map<String, TrafficLedger.Counter>>>>(emptyList())
    val recent: StateFlow<List<Pair<Long, Map<String, TrafficLedger.Counter>>>> = summaries
    suspend fun warm() = mutex.withLock { load() }
    suspend fun record(delta: Map<String, TrafficLedger.Counter>) = mutex.withLock {
        load()
        val day = System.currentTimeMillis() / 86_400_000L
        days = TrafficLedger.add(days, day, delta)
        summaries.value = days.entries.sortedByDescending { it.key }.take(7).map { it.key to it.value }
        val now = System.currentTimeMillis()
        if (now - lastWriteMs < 15_000) return
        lastWriteMs = now
        val rows = days.flatMap { (bucket, nodes) -> nodes.map { (node, amount) -> TrafficRow(bucket, node, amount.up, amount.down) } }
        store.write(BlobNames.TRAFFIC, json.encodeToString(TrafficFile.serializer(), TrafficFile(rows)).toByteArray())
    }
    private suspend fun load() {
        if (loaded) return
        loaded = true
        val bytes = store.read(BlobNames.TRAFFIC) ?: return
        val file = runCatching { json.decodeFromString(TrafficFile.serializer(), bytes.toString(Charsets.UTF_8)) }.getOrNull() ?: return
        val map = LinkedHashMap<Long, Map<String, TrafficLedger.Counter>>()
        for (row in file.rows) {
            val day = LinkedHashMap(map[row.day].orEmpty())
            day[row.nodeId] = TrafficLedger.Counter(row.up, row.down)
            map[row.day] = day
        }
        days = map
        summaries.value = days.entries.sortedByDescending { it.key }.take(7).map { it.key to it.value }
    }
}

@Serializable private data class TrafficFile(val rows: List<TrafficRow> = emptyList())
@Serializable private data class TrafficRow(val day: Long, val nodeId: String, val up: Long, val down: Long)

object ClipboardImport {
    fun subscriptionUrl(text: String): String? {
        val trimmed = text.trim()
        if (trimmed.contains('\n') || trimmed.contains(' ')) return null
        if (!trimmed.startsWith("https://")) return null
        return trimmed
    }
}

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
            describe(connection.inputStream.use { readLimited(it, 64 * 1024) }.toString(Charsets.UTF_8))
        } finally {
            connection.disconnect()
        }
    }
}

suspend fun tcpRttMillis(host: String, port: Int): Long = withContext(Dispatchers.IO) {
    val socket = Socket()
    try {
        coroutineContext.job.invokeOnCompletion { runCatching { socket.close() } }
        val started = System.nanoTime()
        socket.connect(InetSocketAddress(host, port), CoreLimits.LATENCY_TIMEOUT_MS)
        (System.nanoTime() - started) / 1_000_000
    } finally {
        runCatching { socket.close() }
    }
}

object LanAddress {
    fun ipv4(): String? {
        val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
        for (iface in interfaces) {
            val name = iface.name.orEmpty()
            if (!iface.isUp || iface.isLoopback) continue
            if (name.startsWith("tun") || name.contains("Hangxian", ignoreCase = true) || name.contains("wintun", ignoreCase = true)) continue
            for (address in iface.inetAddresses) {
                if (address is Inet4Address && !address.isLoopbackAddress && !address.isLinkLocalAddress) return address.hostAddress
            }
        }
        return null
    }
}

class LeakProbe {
    data class Report(val exit: String, val dns: LeakCheck.Finding, val ipv6: LeakCheck.Finding, val stun: LeakCheck.Finding)
    suspend fun run(exitUrl: String, stunHost: String, stunPort: Int): Report = withContext(Dispatchers.IO) {
        if (!LeakCheck.exitUrlAllowed(exitUrl)) throw IllegalArgumentException("出口地址不允许")
        SubscriptionUrl.check(exitUrl)
        val exitIp = fetchTrace(exitUrl)
        val dns = LeakCheck.dnsFinding(systemDns())
        val physical = physicalIpv6()
        val ipv6 = LeakCheck.ipv6Finding(physical, exitIp)
        val mapped = stun(stunHost, stunPort)
        Report(exit = exitIp ?: "没有读到", dns = dns, ipv6 = ipv6, stun = LeakCheck.stunFinding(exitIp, mapped, physical.toSet()))
    }
    private fun fetchTrace(url: String): String? {
        val connection = (URL(url).openConnection() as? HttpsURLConnection) ?: return null
        return try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 8_000
            connection.readTimeout = 8_000
            if (connection.responseCode != 200) return null
            LeakCheck.parseTraceIp(connection.inputStream.use { readLimited(it, 64 * 1024) }.toString(Charsets.UTF_8))
        } finally {
            connection.disconnect()
        }
    }
    private fun systemDns(): List<String> {
        // Windows 没有 VPN DNS API。连上后如果系统解析仍指向物理网卡，就算泄漏。
        return emptyList()
    }
    private fun physicalIpv6(): List<String> {
        val found = ArrayList<String>()
        val interfaces = NetworkInterface.getNetworkInterfaces() ?: return found
        for (iface in interfaces) {
            val name = iface.name.orEmpty()
            if (!iface.isUp || iface.isLoopback) continue
            if (name.contains("Hangxian", true) || name.contains("wintun", true) || name.startsWith("tun")) continue
            for (address in iface.inetAddresses) {
                val text = address.hostAddress ?: continue
                if (LeakCheck.isGlobalIpv6(text)) found += text.substringBefore('%')
            }
        }
        return found
    }
    private fun stun(host: String, port: Int): String? {
        val id = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val request = LeakCheck.bindingRequest(id)
        DatagramSocket().use { socket ->
            socket.soTimeout = 4_000
            socket.send(DatagramPacket(request, request.size, java.net.InetAddress.getByName(host), port))
            val buffer = ByteArray(512)
            val response = DatagramPacket(buffer, buffer.size)
            socket.receive(response)
            return LeakCheck.xorMappedAddress(buffer.copyOf(response.length))
        }
    }
}
