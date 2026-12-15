package io.github.thethreedays.singboxclient.session

import android.content.Context
import android.content.Intent
import android.net.VpnService
import androidx.core.content.ContextCompat
import io.github.thethreedays.singboxclient.core.BoxEngine
import io.github.thethreedays.singboxclient.core.CoreLimits
import io.github.thethreedays.singboxclient.core.EngineStatus
import io.github.thethreedays.singboxclient.core.Ewma
import io.github.thethreedays.singboxclient.core.HysteresisSelector
import io.github.thethreedays.singboxclient.core.LatencyRunner
import io.github.thethreedays.singboxclient.core.LiveConnection
import io.github.thethreedays.singboxclient.core.LogLevel
import io.github.thethreedays.singboxclient.core.RuleSetCheck
import io.github.thethreedays.singboxclient.core.RuleSetVerdict
import io.github.thethreedays.singboxclient.core.TrafficSample
import io.github.thethreedays.singboxclient.panel.PanelParseException
import io.github.thethreedays.singboxclient.storage.BlobNames
import io.github.thethreedays.singboxclient.storage.SecureBlobStore
import io.github.thethreedays.singboxclient.subscription.BinaryRuleSet
import io.github.thethreedays.singboxclient.subscription.ConfigCache
import io.github.thethreedays.singboxclient.subscription.ConfigGenerator
import io.github.thethreedays.singboxclient.subscription.ProfileEditor
import io.github.thethreedays.singboxclient.subscription.ProfileSnapshot
import io.github.thethreedays.singboxclient.subscription.ProxyNode
import io.github.thethreedays.singboxclient.subscription.RefreshPolicy
import io.github.thethreedays.singboxclient.subscription.RuleSetPresets
import io.github.thethreedays.singboxclient.subscription.StoredRuleSet
import io.github.thethreedays.singboxclient.subscription.StoredSubscription
import io.github.thethreedays.singboxclient.subscription.SubscriptionParseException
import io.github.thethreedays.singboxclient.subscription.SubscriptionTextParser
import io.github.thethreedays.singboxclient.subscription.SubscriptionTooLargeException
import io.github.thethreedays.singboxclient.subscription.SubscriptionUrl
import io.github.thethreedays.singboxclient.tunnel.TunnelRuntime
import io.github.thethreedays.singboxclient.tunnel.TunnelVpnService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import java.io.IOException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

const val AUTO_NODE_ID = "auto"

class SessionController(
    private val appContext: Context,
    private val repository: ProfileRepository,
    private val store: SecureBlobStore,
    private val http: HttpsSubscriptionClient,
    private val logs: LogHub,
    private val rules: RuleSetFiles,
    private val panelRepository: PanelRepository,
    private val panelHttp: PanelHttp,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val runner = LatencyRunner<ProxyNode>()
    private val configCache = ConfigCache()
    private var snapshot = ProfileSnapshot()
    private var failed = emptySet<String>()
    private var testJob: Job? = null
    private var panel: StoredPanel? = null
    private var panelSubscribeUrl: String? = null
    private val ready = CompletableDeferred<Unit>()
    private var watchedEngine: BoxEngine? = null
    private var engineJob: Job? = null

    private val states = MutableStateFlow(SessionUiState(busy = true))
    val state: StateFlow<SessionUiState> = states

    private val trafficState = MutableStateFlow(TrafficSample())
    val traffic: StateFlow<TrafficSample> = trafficState
    private val connectionState = MutableStateFlow<List<LiveConnection>>(emptyList())
    val liveConnections: StateFlow<List<LiveConnection>> = connectionState

    private val vpnRequests = MutableSharedFlow<Intent>(extraBufferCapacity = 1)
    val vpnPermission: SharedFlow<Intent> = vpnRequests.asSharedFlow()

    val logHub: LogHub get() = logs

    init {
        scope.launch {
            snapshot = withContext(Dispatchers.IO) { repository.load() }
            panel = withContext(Dispatchers.IO) { panelRepository.load() }
            rememberSecrets()
            states.update { it.copy(busy = false) }
            publish()
            syncSchedule()
            if (!ready.isCompleted) ready.complete(Unit)
            panel?.let { stored ->
                launch {
                    try {
                        refreshPanelAccount(stored, announce = false)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        logs.post(LogLevel.WARN, "面板", "暂时无法刷新")
                    }
                }
            }
        }
        scope.launch {
            TunnelRuntime.state.collect {
                publish()
                watchEngine()
            }
        }
    }

    fun importUrl(url: String) {
        val trimmed = url.trim()
        scope.launch {
            states.update { it.copy(busy = true, message = null) }
            try {
                SubscriptionUrl.check(trimmed)
                val id = ProfileEditor.subscriptionIdForUrl(trimmed)
                val existing = snapshot.subscriptions.firstOrNull { it.id == id }
                when (
                    val result = withContext(Dispatchers.IO) {
                        http.fetch(trimmed, existing?.etag, existing?.lastModified)
                    }
                ) {
                    FetchResult.NotModified -> message("订阅没有变化")
                    is FetchResult.Updated -> applyBody(
                        subscription = StoredSubscription(
                            id = id,
                            name = SubscriptionUrl.displayHost(trimmed) ?: "订阅",
                            url = trimmed,
                            etag = result.etag,
                            lastModified = result.lastModified,
                        ),
                        body = result.body,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                message(safeMessage(error))
            } finally {
                states.update { it.copy(busy = false) }
            }
        }
    }

    fun importText(text: String) {
        scope.launch {
            states.update { it.copy(busy = true, message = null) }
            try {
                applyBody(
                    subscription = StoredSubscription(
                        id = ProfileEditor.LOCAL_SUBSCRIPTION_ID,
                        name = "本地导入",
                    ),
                    body = text,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                message(safeMessage(error))
            } finally {
                states.update { it.copy(busy = false) }
            }
        }
    }

    fun refresh(id: String) {
        val url = snapshot.subscriptions.firstOrNull { it.id == id }?.url ?: return
        importUrl(url)
    }

    fun delete(id: String) {
        scope.launch {
            mutate { current ->
                val subscriptions = current.subscriptions.filter { it.id != id }
                val stillUsed = subscriptions.flatMap { it.nodeIds }.toHashSet()
                current.copy(
                    subscriptions = subscriptions,
                    nodes = current.nodes.filter { it.id in stillUsed },
                    ewmaMs = current.ewmaMs.filterKeys { it in stillUsed },
                    selectedNodeId = current.selectedNodeId?.takeIf { it in stillUsed },
                    recommendedNodeId = current.recommendedNodeId?.takeIf { it in stillUsed },
                )
            }
        }
    }

    fun select(id: String) {
        scope.launch {
            if (id == AUTO_NODE_ID) {
                mutate { it.copy(autoSelect = true) }
            } else {
                mutate { it.copy(autoSelect = false, selectedNodeId = id) }
            }
        }
    }

    fun setFakeIp(enabled: Boolean) {
        scope.launch { mutate { it.copy(settings = it.settings.copy(fakeIp = enabled)) } }
    }

    fun setDnsRace(enabled: Boolean) {
        scope.launch { mutate { it.copy(settings = it.settings.copy(dnsRace = enabled)) } }
    }

    fun connect() {
        val linked = TunnelRuntime.host?.capabilities?.libboxLinked == true
        if (!linked) {
            message("尚未链入 libbox，不能连接。请先按文档构建核心。")
            return
        }
        if (snapshot.nodes.isEmpty()) {
            message("还没有节点")
            return
        }
        scope.launch {
            val config = withContext(Dispatchers.Default) { buildConfig() }
            // 配置含密钥，写进加密文件。不能放进启动服务的 Intent。
            withContext(Dispatchers.IO) {
                store.write(BlobNames.ACTIVE_CONFIG, config.toByteArray(Charsets.UTF_8))
            }
            val prepare = VpnService.prepare(appContext)
            if (prepare != null) {
                vpnRequests.emit(prepare)
            } else {
                startService()
            }
        }
    }

    fun onVpnPermissionGranted() = startService()

    fun onVpnPermissionDenied() {
        message("没有 VPN 权限，无法连接")
    }

    fun disconnect() {
        appContext.startService(
            Intent(appContext, TunnelVpnService::class.java).setAction(TunnelVpnService.ACTION_STOP),
        )
    }

    fun consumeMessage() {
        states.update { it.copy(message = null) }
    }

    fun testLatency() {
        val nodes = snapshot.nodes
        if (nodes.isEmpty() || states.value.testing) return
        testJob?.cancel()
        testJob = scope.launch {
            states.update { it.copy(testing = true) }
            val core = TunnelRuntime.activeEngine?.takeIf {
                it.capabilities.urlTest && it.state.value.status == EngineStatus.Started
            }
            val ewma = snapshot.ewmaMs.toMutableMap()
            val failedNow = failed.toMutableSet()
            try {
                runner.probe(nodes) { node ->
                    if (core != null) {
                        try {
                            coreUrlTest(core, node)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            // 核心测速失败时退回 TCP。TCP 只能说明端口通，不能说明协议通。
                            tcpRttMillis(node.server, node.port)
                        }
                    } else {
                        tcpRttMillis(node.server, node.port)
                    }
                }.collect { event ->
                    val id = event.item.id
                    val rtt = event.result.getOrNull()
                    if (rtt != null) {
                        ewma[id] = Ewma.next(ewma[id], rtt.toDouble())
                        failedNow.remove(id)
                    } else {
                        failedNow += id
                    }
                    failed = failedNow
                    publish(ewma)
                }
                // 一批测完再做迟滞。中途样本不齐，提前切换推荐节点会抖动。
                val recommended = HysteresisSelector.choose(snapshot.recommendedNodeId, ewma)
                mutate { it.copy(ewmaMs = ewma.toMap(), recommendedNodeId = recommended) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } finally {
                states.update { it.copy(testing = false) }
            }
        }
    }

    fun setSubscriptionInterval(hours: Int) {
        val allowed = setOf(0, 6, 12, 24)
        if (hours !in allowed) return
        scope.launch {
            mutate { it.copy(settings = it.settings.copy(subscriptionUpdateHours = hours)) }
            syncSchedule()
        }
    }

    fun setAppLock(enabled: Boolean) {
        scope.launch {
            mutate { it.copy(settings = it.settings.copy(appLock = enabled)) }
        }
    }

    fun addRuleSet(url: String, outbound: String, title: String, tag: String, pin: String?) {
        scope.launch {
            states.update { it.copy(busy = true, message = null) }
            try {
                installRuleSet(
                    id = ProfileEditor.subscriptionIdForUrl(url.trim()),
                    url = url.trim(),
                    outbound = outbound,
                    title = title,
                    tag = tag,
                    pin = pin?.trim()?.ifBlank { null },
                    intervalHours = 24,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                message(safeMessage(error))
            } finally {
                states.update { it.copy(busy = false) }
            }
        }
    }

    fun addPreset(index: Int) {
        val preset = RuleSetPresets.all.getOrNull(index) ?: return
        addRuleSet(preset.httpsUrl, preset.outbound, preset.title, preset.tag, pin = null)
    }

    fun removeRuleSet(id: String) {
        scope.launch {
            val existing = snapshot.ruleSets.firstOrNull { it.id == id } ?: return@launch
            rules.delete(existing.fileName)
            mutate { current -> current.copy(ruleSets = current.ruleSets.filter { it.id != id }) }
            syncSchedule()
        }
    }

    fun setRuleOutbound(id: String, outbound: String) {
        if (outbound !in setOf("proxy", "direct", "block")) return
        scope.launch {
            mutate { current ->
                current.copy(
                    ruleSets = current.ruleSets.map { if (it.id == id) it.copy(outbound = outbound) else it },
                )
            }
        }
    }

    fun closeLiveConnection(id: String) {
        scope.launch {
            val closed = withContext(Dispatchers.IO) {
                TunnelRuntime.activeEngine?.closeConnection(id) == true
            }
            if (!closed) message("当前没有可以关闭连接的核心")
        }
    }

    fun loginPanel(baseUrl: String, email: String, password: String) {
        scope.launch {
            states.update { it.copy(busy = true, message = null) }
            try {
                val origin = PanelUrls.origin(baseUrl)
                val login = panelHttp.login(origin, email.trim(), password)
                val stored = StoredPanel(
                    adapterId = "v2board",
                    baseUrl = origin,
                    authData = login.authData,
                    email = email.trim(),
                )
                withContext(Dispatchers.IO) { panelRepository.save(stored) }
                panel = stored
                refreshPanelAccount(stored, announce = true)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                message(safeMessage(error))
            } finally {
                states.update { it.copy(busy = false) }
            }
        }
    }

    fun logoutPanel() {
        scope.launch {
            panel = null
            panelSubscribeUrl = null
            withContext(Dispatchers.IO) { panelRepository.clear() }
            publish()
            message("已退出面板。服务端令牌可能要等它自己过期")
        }
    }

    fun importPanelSubscription() {
        val url = panelSubscribeUrl
        if (url.isNullOrBlank()) {
            message("还没有订阅地址")
            return
        }
        importUrl(url)
    }

    suspend fun runMaintenance() {
        ready.await()
        if (RefreshPolicy.subscriptionsDue(snapshot.settings.subscriptionUpdateHours)) {
            for (item in snapshot.subscriptions.toList()) {
                val url = item.url ?: continue
                try {
                    when (val result = withContext(Dispatchers.IO) { http.fetch(url, item.etag, item.lastModified) }) {
                        FetchResult.NotModified -> logs.post(LogLevel.INFO, "订阅", "没有变化")
                        is FetchResult.Updated -> applyBody(
                            subscription = item.copy(etag = result.etag, lastModified = result.lastModified),
                            body = result.body,
                            announce = false,
                        )
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    // 失败留下这一份订阅原来的节点。不把异常原文写进日志，里面可能有地址。
                    logs.post(LogLevel.WARN, "订阅", safeMessage(error))
                }
            }
        }
        val now = System.currentTimeMillis()
        for (item in snapshot.ruleSets.toList()) {
            if (!RefreshPolicy.ruleSetDue(item.updatedAtEpochMs, item.intervalHours, now)) continue
            try {
                installRuleSet(
                    id = item.id,
                    url = item.httpsUrl,
                    outbound = item.outbound,
                    title = item.title,
                    tag = item.tag,
                    pin = item.sha256Pin,
                    intervalHours = item.intervalHours,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                logs.post(LogLevel.WARN, "规则", safeMessage(error))
            }
        }
    }

    private suspend fun installRuleSet(
        id: String,
        url: String,
        outbound: String,
        title: String,
        tag: String,
        pin: String?,
        intervalHours: Int,
    ) {
        SubscriptionUrl.check(url)
        val bytes = http.fetchBytes(url)
        when (val verdict = RuleSetCheck.decide(bytes, pin)) {
            is RuleSetVerdict.Rejected -> {
                message(verdict.reason)
                logs.post(LogLevel.WARN, "规则", verdict.reason)
            }
            is RuleSetVerdict.Accepted -> {
                val fileName = "$id.srs"
                rules.write(fileName, bytes)
                val stored = StoredRuleSet(
                    id = id,
                    tag = safeTag(tag, id),
                    title = title.ifBlank { SubscriptionUrl.displayHost(url) ?: "规则集" },
                    httpsUrl = url,
                    outbound = outbound,
                    sha256Pin = pin,
                    observedSha256 = verdict.sha256,
                    intervalHours = intervalHours,
                    updatedAtEpochMs = System.currentTimeMillis(),
                    fileName = fileName,
                )
                mutate { current ->
                    current.copy(ruleSets = current.ruleSets.filter { it.id != id } + stored)
                }
                syncSchedule()
                logs.post(LogLevel.INFO, "规则", "已更新")
            }
        }
    }

    private suspend fun refreshPanelAccount(stored: StoredPanel, announce: Boolean) {
        val account = panelHttp.account(stored.baseUrl, stored.authData)
        panelSubscribeUrl = account.subscribeUrl
        val usage = formatUsage(account.uploadBytes, account.downloadBytes, account.totalBytes)
        val expiry = account.expireAtEpochSec?.let { epoch ->
            java.time.Instant.ofEpochSecond(epoch).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()
        }
        panelUsage = if (expiry == null) usage else "$usage · 到期 $expiry"
        panelPlanName = account.planName
        rememberSecrets()
        publish()
        if (announce) message("已登录面板")
    }

    private var panelUsage: String? = null
    private var panelPlanName: String? = null

    private fun formatUsage(upload: Long, download: Long, total: Long): String {
        val used = upload + download
        return "${formatBytes(used)} / ${formatBytes(total)}"
    }

    private suspend fun applyBody(subscription: StoredSubscription, body: String, announce: Boolean = true) {
        val parsed = try {
            withContext(Dispatchers.Default) { SubscriptionTextParser.parse(body) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            // 解析失败不调用 upsert，磁盘上的旧节点还在。
            if (announce) message(safeMessage(error))
            else logs.post(LogLevel.WARN, "订阅", safeMessage(error))
            return
        }
        if (parsed.nodes.isEmpty()) {
            if (announce) message("没有解析到节点")
            return
        }
        mutate { current ->
            ProfileEditor.upsert(current, subscription, parsed.nodes, System.currentTimeMillis()).first
        }
        if (announce) {
            val skipped = if (parsed.skipped > 0) "，跳过 ${parsed.skipped} 条" else ""
            message("已导入 ${parsed.nodes.size} 个节点$skipped")
        } else {
            logs.post(LogLevel.INFO, "订阅", "已更新 ${parsed.nodes.size} 个节点")
        }
    }

    private suspend fun mutate(block: (ProfileSnapshot) -> ProfileSnapshot) {
        snapshot = withContext(Dispatchers.IO) { repository.update(block) }
        publish()
    }

    private fun buildConfig(): String {
        val installed = installedRuleSets()
        val key = ConfigGenerator.cacheKey(
            nodes = snapshot.nodes,
            selectedNodeId = snapshot.selectedNodeId,
            autoSelect = snapshot.autoSelect,
            settings = snapshot.settings,
            ruleSets = installed,
        )
        return configCache.getOrBuild(key) {
            ConfigGenerator.generate(
                nodes = snapshot.nodes,
                selectedNodeId = snapshot.selectedNodeId,
                autoSelect = snapshot.autoSelect,
                settings = snapshot.settings,
                ruleSets = installed,
            )
        }
    }

    private fun installedRuleSets(): List<BinaryRuleSet> = snapshot.ruleSets.mapNotNull { item ->
        val name = item.fileName ?: return@mapNotNull null
        val file = rules.file(name)
        if (!file.isFile) return@mapNotNull null
        runCatching {
            BinaryRuleSet(item.tag, item.httpsUrl, item.outbound, file.absolutePath)
        }.getOrNull()
    }

    private fun watchEngine() {
        val engine = TunnelRuntime.activeEngine
        if (engine === watchedEngine) return
        engineJob?.cancel()
        watchedEngine = engine
        if (engine == null) {
            trafficState.value = TrafficSample()
            connectionState.value = emptyList()
            return
        }
        engineJob = scope.launch {
            launch { engine.traffic.collect { trafficState.value = it } }
            launch { engine.connections.collect { connectionState.value = it } }
        }
    }

    private fun rememberSecrets() {
        val values = ArrayList<String>()
        snapshot.subscriptions.mapNotNullTo(values) { it.url }
        snapshot.nodes.forEach { node ->
            values += node.server
            if (node.secret.length >= 6) values += node.secret
        }
        panelSubscribeUrl?.let { values += it }
        logs.setSecrets(values)
    }

    private fun syncSchedule() {
        val hours = MaintenanceScheduler.periodHours(snapshot.settings.subscriptionUpdateHours, snapshot.ruleSets)
        MaintenanceScheduler.sync(appContext, hours)
    }

    private fun safeTag(tag: String, id: String): String {
        val cleaned = tag.filter { it.isLetterOrDigit() || it == '_' || it == '-' }.take(32)
        return cleaned.ifBlank { "rs${id.take(16)}" }
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val units = arrayOf("KiB", "MiB", "GiB", "TiB")
        var value = bytes.toDouble()
        var unit = "B"
        for (name in units) {
            value /= 1024.0
            unit = name
            if (value < 1024) break
        }
        return String.format("%.1f %s", value, unit)
    }

    private suspend fun coreUrlTest(engine: BoxEngine, node: ProxyNode): Long = coroutineScope {
        val started = System.currentTimeMillis()
        val waiter = async {
            withTimeout(CoreLimits.LATENCY_TIMEOUT_MS.toLong()) {
                engine.urlTestResults.first { it.tag == node.tag && it.testedAtEpochMs >= started }
            }
        }
        yield()
        if (!engine.urlTest(node.tag)) {
            waiter.cancel()
            throw IOException("urltest")
        }
        waiter.await().delayMs.toLong()
    }

    private fun startService() {
        ContextCompat.startForegroundService(
            appContext,
            Intent(appContext, TunnelVpnService::class.java),
        )
    }

    private fun publish(ewma: Map<String, Double> = snapshot.ewmaMs) {
        val engineState = TunnelRuntime.state.value
        val recommended = snapshot.nodes.firstOrNull { it.id == snapshot.recommendedNodeId }
        val current = states.value
        states.value = SessionUiState(
            busy = current.busy,
            testing = current.testing,
            message = current.message,
            libboxLinked = TunnelRuntime.host?.capabilities?.libboxLinked == true,
            trafficAvailable = TunnelRuntime.host?.capabilities?.traffic == true,
            status = engineState.status,
            statusDetail = engineState.message,
            autoSelect = snapshot.autoSelect,
            selectedNodeId = snapshot.selectedNodeId,
            recommendedName = recommended?.name,
            fakeIp = snapshot.settings.fakeIp,
            dnsRace = snapshot.settings.dnsRace,
            subscriptionUpdateHours = snapshot.settings.subscriptionUpdateHours,
            appLock = snapshot.settings.appLock,
            nodes = snapshot.nodes.map { node ->
                NodeRow(
                    id = node.id,
                    name = node.name,
                    protocol = node.protocol,
                    endpoint = "${node.server}:${node.port}",
                    latencyLabel = when {
                        ewma[node.id] != null -> "${ewma[node.id]!!.toInt()} ms"
                        node.id in failed -> "失败"
                        else -> "未测试"
                    },
                    selected = !snapshot.autoSelect && snapshot.selectedNodeId == node.id,
                )
            },
            subscriptions = snapshot.subscriptions.map { item ->
                SubscriptionRow(
                    id = item.id,
                    name = item.name,
                    detail = "${item.nodeIds.size} 个节点",
                    remote = item.url != null,
                )
            },
            ruleSets = snapshot.ruleSets.map { item ->
                RuleSetRow(
                    id = item.id,
                    title = item.title,
                    outbound = item.outbound,
                    detail = item.observedSha256?.take(12)?.let { "SHA-256 $it…" } ?: "尚未校验",
                )
            },
            panelEmail = panel?.email,
            panelPlan = panelPlanName,
            panelUsage = panelUsage,
        )
        rememberSecrets()
    }

    private fun message(text: String) {
        states.update { it.copy(message = text) }
    }

    private fun safeMessage(error: Throwable): String = when (error) {
        is SubscriptionParseException -> error.message ?: "订阅无法使用"
        is PanelParseException -> error.message ?: "面板无法使用"
        is SubscriptionTooLargeException -> "订阅太大，已拒绝"
        is UnknownHostException -> "域名无法解析"
        is SSLException -> "证书校验失败"
        else -> "导入失败"
    }
}
