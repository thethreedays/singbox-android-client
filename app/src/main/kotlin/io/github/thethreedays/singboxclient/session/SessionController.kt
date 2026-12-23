package io.github.thethreedays.singboxclient.session

import android.content.Context
import android.content.Intent
import android.net.VpnService
import io.github.thethreedays.singboxclient.core.BoxEngine
import io.github.thethreedays.singboxclient.core.CoreLimits
import io.github.thethreedays.singboxclient.core.EngineStatus
import io.github.thethreedays.singboxclient.core.Ewma
import io.github.thethreedays.singboxclient.core.HysteresisSelector
import io.github.thethreedays.singboxclient.core.LatencyRunner
import io.github.thethreedays.singboxclient.core.LiveConnection
import io.github.thethreedays.singboxclient.core.LogLevel
import io.github.thethreedays.singboxclient.core.PowerPolicy
import io.github.thethreedays.singboxclient.core.RuleSetCheck
import io.github.thethreedays.singboxclient.core.TrafficLedger
import io.github.thethreedays.singboxclient.core.RuleSetVerdict
import io.github.thethreedays.singboxclient.core.TrafficSample
import io.github.thethreedays.singboxclient.panel.PanelParseException
import io.github.thethreedays.singboxclient.storage.BlobNames
import io.github.thethreedays.singboxclient.storage.SecureBlobStore
import io.github.thethreedays.singboxclient.subscription.BinaryRuleSet
import io.github.thethreedays.singboxclient.subscription.ConfigCache
import io.github.thethreedays.singboxclient.subscription.ConfigGenerator
import io.github.thethreedays.singboxclient.subscription.ConnectionMatch
import io.github.thethreedays.singboxclient.subscription.DnsUpstream
import io.github.thethreedays.singboxclient.subscription.FetchPolicy
import io.github.thethreedays.singboxclient.subscription.LatencyEndpoint
import io.github.thethreedays.singboxclient.subscription.ManualNode
import io.github.thethreedays.singboxclient.subscription.NodeDedup
import io.github.thethreedays.singboxclient.subscription.StrategyTemplates
import io.github.thethreedays.singboxclient.subscription.NodeDraft
import io.github.thethreedays.singboxclient.subscription.PolicyGroup
import io.github.thethreedays.singboxclient.subscription.ProfileBook
import io.github.thethreedays.singboxclient.subscription.ProfileEditor
import io.github.thethreedays.singboxclient.subscription.ProfileSnapshot
import io.github.thethreedays.singboxclient.subscription.ShareLinkEncoder
import io.github.thethreedays.singboxclient.subscription.StoredProfile
import io.github.thethreedays.singboxclient.subscription.ProxyNode
import io.github.thethreedays.singboxclient.subscription.RefreshPolicy
import io.github.thethreedays.singboxclient.subscription.RuleSetPresets
import io.github.thethreedays.singboxclient.subscription.WebContentBlocking
import io.github.thethreedays.singboxclient.subscription.StoredRuleSet
import io.github.thethreedays.singboxclient.subscription.StoredSubscription
import io.github.thethreedays.singboxclient.subscription.SubscriptionParseException
import io.github.thethreedays.singboxclient.subscription.SubscriptionTextParser
import io.github.thethreedays.singboxclient.subscription.SubscriptionTooLargeException
import io.github.thethreedays.singboxclient.subscription.SubscriptionUrl
import io.github.thethreedays.singboxclient.subscription.UserSettings
import io.github.thethreedays.singboxclient.tunnel.TunnelRuntime
import io.github.thethreedays.singboxclient.tunnel.TunnelCapture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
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
import kotlinx.coroutines.withTimeoutOrNull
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
    // 界面点出来的协程如果漏了异常，不能把进程打死。取消仍按原样结束。
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, error ->
            if (error is CancellationException) return@CoroutineExceptionHandler
            message(GuardedCall.warning("后台操作", error))
        },
    )
    private val configCache = ConfigCache()
    private var book = ProfileBook()
    private val snapshot: ProfileSnapshot get() = book.active
    private val trafficHistory = TrafficHistory(store)
    private var failed = emptySet<String>()
    private var testJob: Job? = null
    private var panel: StoredPanel? = null
    private var panelSubscribeUrl: String? = null
    // publish() 会在构造期间被 Main.immediate 立刻跑到。这三项必须先初始化，
    // 否则 panelNotices 还是 null，SessionUiState 的非空检查会把进程打死。
    private var panelUsage: String? = null
    private var panelPlanName: String? = null
    private var panelNotices: List<String> = emptyList()
    private val ready = CompletableDeferred<Unit>()
    private var watchedEngine: BoxEngine? = null
    private var engineJob: Job? = null

    private val states = MutableStateFlow(SessionUiState(busy = true, loaded = false))
    val state: StateFlow<SessionUiState> = states

    private val trafficState = MutableStateFlow(TrafficSample())
    val traffic: StateFlow<TrafficSample> = trafficState
    private val connectionState = MutableStateFlow<List<LiveConnection>>(emptyList())
    val liveConnections: StateFlow<List<LiveConnection>> = connectionState

    private val vpnRequests = MutableSharedFlow<Intent>(extraBufferCapacity = 1)
    val vpnPermission: SharedFlow<Intent> = vpnRequests.asSharedFlow()
    private val notificationRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val notificationPermission: SharedFlow<Unit> = notificationRequests.asSharedFlow()

    val logHub: LogHub get() = logs
    val trafficDays get() = trafficHistory.recent
    private val leakState = MutableStateFlow<String?>(null)
    private var lockdownState = io.github.thethreedays.singboxclient.core.LockdownState(false, false)
    private var captivePortal = false
    private var integrityWarnings: List<String> = emptyList()
    private val throughput = HashMap<String, Long>()
    private var lastTransport: String? = null
    val leakReport: StateFlow<String?> = leakState

    init {
        scope.launch {
            try {
                book = withContext(Dispatchers.IO) { repository.load() }
                panel = withContext(Dispatchers.IO) { panelRepository.load() }
                rememberSecrets()
                if (repository.unreadable) {
                    // 解密失败不能当成新安装。先提示，并且后面的写入会被仓库拒绝。
                    message("本地配置无法解密，已保留原文件。")
                }
                states.update { it.copy(busy = false, loaded = true) }
                publish()
                syncSchedule()
                launch { trafficHistory.warm() }
                watchNetwork()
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
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                states.update { it.copy(busy = false, loaded = true) }
                message("本地配置读取失败")
            } finally {
                if (!ready.isCompleted) ready.complete(Unit)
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
                        fetchSubscription(trimmed, existing?.etag, existing?.lastModified, existing?.fetchMode)
                    }
                ) {
                    FetchResult.NotModified -> message("订阅没有变化")
                    is FetchResult.Updated -> applyBody(
                        subscription = StoredSubscription(
                            id = id,
                            name = existing?.name ?: SubscriptionUrl.displayHost(trimmed) ?: "订阅",
                            url = trimmed,
                            etag = result.etag,
                            lastModified = result.lastModified,
                            fetchMode = existing?.fetchMode.orEmpty(),
                        ).withUsage(result),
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

    fun importClipboard(text: String) {
        // 只处理用户刚贴进来的内容。单行 https 当订阅去拉，其余按分享链接解析。
        val url = ClipboardImport.subscriptionUrl(text)
        if (url != null) importUrl(url) else importText(text)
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
                    favoriteIds = current.favoriteIds.filter { it in stillUsed },
                    pinnedNodeIds = current.pinnedNodeIds.filter { it in stillUsed },
                    chain = current.chain.filter { it in stillUsed },
                    groups = current.groups.map { group ->
                        group.copy(nodeIds = group.nodeIds.filter { it in stillUsed }, activeNodeId = group.activeNodeId?.takeIf { it in stillUsed })
                    },
                )
            }
        }
    }

    fun select(id: String) {
        scope.launch {
            if (id == AUTO_NODE_ID) {
                mutate { it.copy(autoSelect = true, activeGroupId = null) }
            } else {
                mutate { it.copy(autoSelect = false, selectedNodeId = id, activeGroupId = null) }
            }
            if (TunnelRuntime.state.value.status == EngineStatus.Started) {
                switchLiveOutbound()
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
        if (snapshot.nodes.isEmpty() && !snapshot.useRawConfig) {
            message("还没有节点")
            return
        }
        scope.launch {
            try {
                ready.await()
                if (repository.unreadable) {
                    message("本地配置无法解密，已保留原文件。")
                    return@launch
                }
                val config = withContext(Dispatchers.Default) { buildConfig() }
                // 配置含密钥，写进加密文件。不能放进启动服务的 Intent。
                withContext(Dispatchers.IO) {
                    store.write(BlobNames.ACTIVE_CONFIG, config.toByteArray(Charsets.UTF_8))
                }
                if (!snapshot.settings.tunEnabled) {
                    // 仅本地代理不申请 VPN，也不打开 TUN。
                    if (snapshot.useRawConfig) {
                        message("原始自定义 JSON 需要 TUN 全隧道模式")
                        return@launch
                    }
                    startService()
                    return@launch
                }
                val prepare = try {
                    VpnService.prepare(appContext)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    message(GuardedCall.warning("VPN 授权", error))
                    return@launch
                }
                if (prepare != null) {
                    vpnRequests.emit(prepare)
                } else {
                    startService()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                message(connectFailure(error))
            }
        }
    }

    fun onVpnPermissionGranted() = startService()

    fun onVpnPermissionDenied() {
        message("没有 VPN 权限，无法连接")
    }

    fun disconnect() {
        TunnelCapture.stop(appContext)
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
            val probe = LatencyRunner<ProxyNode>(maxConcurrency = PowerPolicy.latencyConcurrency(book.powerSaver, powerSaveMode()))
            val core = TunnelRuntime.activeEngine?.takeIf {
                it.capabilities.urlTest && it.state.value.status == EngineStatus.Started
            }
            val ewma = snapshot.ewmaMs.toMutableMap()
            val failedNow = failed.toMutableSet()
            try {
                probe.probe(nodes) { node ->
                    if (core != null) {
                        try {
                            // 连接后核心 URLTest 用的就是配置里的探测地址。
                            coreUrlTest(core, node)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            // 核心测速失败时退回 TCP。TCP 只能说明端口通，不能说明协议通。
                            tcpRttMillis(node.server, node.port)
                        }
                    } else {
                        // 未连接时测不到节点上的 HTTPS 探测，只测端口。地址仍写进下次生成的 urltest。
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
                val samples = ewma.map { (id, latency) ->
                    io.github.thethreedays.singboxclient.core.NodeSample(
                        id = id,
                        latencyMs = latency,
                        loss = if (id in failedNow) 1.0 else 0.0,
                        downBytesPerSec = throughput[id] ?: 0L,
                    )
                }
                val recommended = io.github.thethreedays.singboxclient.core.NodeScore.choose(snapshot.recommendedNodeId, samples)
                mutate { current ->
                    current.copy(
                        ewmaMs = ewma.toMap(),
                        recommendedNodeId = recommended,
                        groups = current.groups.map { group ->
                            if (group.kind != PolicyGroup.FALLBACK) group
                            else group.copy(activeNodeId = group.nodeIds.firstOrNull { it !in failedNow } ?: group.activeNodeId)
                        },
                    )
                }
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

    fun setAppLock(enabled: Boolean) = updateBook { it.copy(appLock = enabled) }

    fun setSecureScreen(enabled: Boolean) = updateBook { it.copy(secureScreen = enabled) }

    fun setTheme(mode: String) {
        if (mode !in setOf("system", "light", "dark")) return
        updateBook { it.copy(theme = mode) }
    }

    fun setLanguage(mode: String) {
        if (mode !in setOf("system", "zh", "zh-TW", "en", "ja")) return
        updateBook { it.copy(language = mode) }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        updateBook { it.copy(notificationsEnabled = enabled) }
        if (enabled) requestNotificationPermission()
    }

    fun requestNotificationPermission() {
        notificationRequests.tryEmit(Unit)
    }

    fun setWebContentBlocking(enabled: Boolean) {
        scope.launch {
            states.update { it.copy(busy = true, message = null) }
            try {
                if (enabled) {
                    // 只补托管标签。用户自己加的规则集留着。
                    for (preset in WebContentBlocking.missing(snapshot.ruleSets)) {
                        installRuleSet(
                            id = ProfileEditor.subscriptionIdForUrl(preset.httpsUrl),
                            url = preset.httpsUrl,
                            outbound = preset.outbound,
                            title = preset.title,
                            tag = preset.tag,
                            pin = null,
                            intervalHours = 24,
                        )
                    }
                } else {
                    val managed = WebContentBlocking.managed(snapshot.ruleSets)
                    managed.forEach { rules.delete(it.fileName) }
                    val ids = managed.map { it.id }.toSet()
                    mutate { current -> current.copy(ruleSets = current.ruleSets.filter { it.id !in ids }) }
                    syncSchedule()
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

    fun runDiagnostics() {
        if (states.value.diagnosing) return
        scope.launch {
            states.update { it.copy(diagnosing = true) }
            try {
                diagnosticFaultForTest?.let { throw it }
                refreshSecurity()
                val node = diagnosticNode()
                val resolved = ArrayList<String>()
                var resolveError: String? = null
                if (node != null) {
                    try {
                        val addresses = withContext(Dispatchers.IO) {
                            java.net.InetAddress.getAllByName(node.server).mapNotNull { it.hostAddress }
                        }
                        resolved += addresses
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        resolveError = error.message ?: "域名无法解析"
                    }
                }
                var latency: Long? = null
                var latencyError: String? = null
                if (node != null) {
                    try {
                        latency = tcpRttMillis(node.server, node.port)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        latencyError = error.message ?: "节点端口没有响应"
                    }
                }
                var leak: LeakProbe.Report? = null
                var leakError: String? = null
                if (TunnelRuntime.state.value.status == EngineStatus.Started) {
                    try {
                        leak = LeakProbe(appContext).run(book.leakExitUrl, book.leakStunHost, book.leakStunPort)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        leakError = safeMessage(error)
                    }
                }
                val steps = try {
                    ConnectionDiagnostics.evaluate(
                        DiagInput(
                            vpnGranted = GuardedCall.orElse(false) { VpnService.prepare(appContext) == null },
                            tunEnabled = snapshot.settings.tunEnabled,
                            alwaysOn = lockdownState.alwaysOn,
                            blockWithoutVpn = lockdownState.blockWithoutVpn,
                            status = TunnelRuntime.state.value.status,
                            libboxLinked = TunnelRuntime.host?.capabilities?.libboxLinked == true,
                            nodeName = node?.name,
                            nodeServer = node?.server,
                            resolved = resolved,
                            resolveError = resolveError,
                            latencyMs = latency,
                            latencyError = latencyError,
                            leak = leak,
                            leakError = leakError,
                        ),
                    )
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    listOf(DiagStep("guard", "连接诊断", DiagLevel.Warn, GuardedCall.warning("连接诊断", error)))
                }
                states.update { it.copy(diagnostics = steps) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                states.update {
                    it.copy(diagnostics = listOf(DiagStep("guard", "连接诊断", DiagLevel.Warn, GuardedCall.warning("连接诊断", error))))
                }
                message(GuardedCall.warning("连接诊断", error))
            } finally {
                states.update { it.copy(diagnosing = false) }
            }
        }
    }

    private fun diagnosticNode(): ProxyNode? {
        val id = if (snapshot.autoSelect) snapshot.recommendedNodeId else snapshot.selectedNodeId
        return snapshot.nodes.firstOrNull { it.id == id } ?: snapshot.nodes.firstOrNull()
    }

    fun setPowerSaver(enabled: Boolean) = updateBook { it.copy(powerSaver = enabled) }

    fun setSplitDns(enabled: Boolean) {
        if (enabled && snapshot.ruleSets.none { it.tag == "geosite-cn" && it.fileName != null }) {
            message("先添加并下载中国大陆域名规则集，两边的查询才能分开")
            return
        }
        scope.launch { mutate { it.copy(settings = it.settings.copy(splitDns = enabled)) } }
    }

    fun setEvasion(fragment: Boolean, record: Boolean, padding: Boolean, quic: Boolean, hop: Boolean) {
        scope.launch {
            mutate {
                it.copy(
                    settings = it.settings.copy(
                        tlsFragment = fragment,
                        recordFragment = record,
                        muxPadding = padding,
                        blockQuic = quic,
                        portHop = hop,
                    ),
                )
            }
        }
    }

    fun setDuressPin(pin: String) {
        if (!io.github.thethreedays.singboxclient.core.DuressPin.acceptable(pin)) {
            message("胁迫密码是 6 到 12 位数字")
            return
        }
        val salt = io.github.thethreedays.singboxclient.core.DuressPin.newSalt()
        val hash = io.github.thethreedays.singboxclient.core.DuressPin.hash(pin.toCharArray(), salt)
        updateBook { it.copy(duressSalt = salt.toHex(), duressHash = hash.toHex()) }
        message("胁迫密码已保存。输对它会清除数据，不会解锁")
    }

    fun submitDuress(pin: String): Boolean {
        val salt = book.duressSalt.fromHex() ?: return false
        val hash = book.duressHash.fromHex() ?: return false
        val chars = pin.toCharArray()
        val matched = try {
            io.github.thethreedays.singboxclient.core.DuressPin.matches(chars, salt, hash)
        } finally {
            chars.fill('\u0000')
        }
        if (!matched) return false
        panicWipe()
        return true
    }

    fun panicWipe() {
        scope.launch {
            if (TunnelRuntime.state.value.status == EngineStatus.Started || TunnelRuntime.state.value.status == EngineStatus.Starting) {
                disconnect()
            }
            withContext(Dispatchers.IO) {
                store.wipe()
                rules.clear()
            }
            book = ProfileBook()
            panel = null
            panelSubscribeUrl = null
            publish()
            message("本机的订阅、密钥和流量记录已清除")
        }
    }

    @Volatile
    internal var securityFaultForTest: Throwable? = null

    @Volatile
    internal var diagnosticFaultForTest: Throwable? = null

    fun refreshSecurity() {
        try {
            securityFaultForTest?.let { throw it }
            val resolver = appContext.contentResolver
            // Android 16 上读 always-on 设置可能抛 SecurityException。读不到就当没打开，页面仍能进来。
            val alwaysOn = GuardedCall.orElse(null) {
                android.provider.Settings.Secure.getString(resolver, "always_on_vpn_app")
            }
            val lockdown = GuardedCall.orElse(null) {
                android.provider.Settings.Secure.getString(resolver, "always_on_vpn_lockdown")
            }
            lockdownState = io.github.thethreedays.singboxclient.core.VpnLockdown.assess(alwaysOn, lockdown, appContext.packageName)
            captivePortal = portalPresent()
            integrityWarnings = io.github.thethreedays.singboxclient.core.Integrity.warnings(collectIntegrity()).map { it.detail }
            publish()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            integrityWarnings = listOf(GuardedCall.warning("安全检查", error))
            publish()
            message(GuardedCall.warning("安全检查", error))
        }
    }

    fun openPortal() {
        val manager = appContext.getSystemService(android.net.ConnectivityManager::class.java) ?: return
        val network = GuardedCall.orElse(null) {
            manager.allNetworks.firstOrNull { candidate ->
                val caps = manager.getNetworkCapabilities(candidate) ?: return@firstOrNull false
                caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)
            }
        }
        if (network == null) {
            message("没有发现需要登录的网络")
            return
        }
        // 系统门户界面绑定到这块物理网络。其余流量仍在隧道里。
        // 这个方法在部分 SDK 存根里被标成隐藏，所以用反射调用，失败就让用户自己打开设置。
        val opened = runCatching {
            android.net.ConnectivityManager::class.java
                .getMethod("startCaptivePortalApp", android.net.Network::class.java)
                .invoke(manager, network)
        }.isSuccess
        if (!opened) message("请到系统设置里登录这个网络")
    }

    fun setCoreTuning(fastOpen: Boolean, multipath: Boolean, upMbps: Int, downMbps: Int) {
        val up = upMbps.coerceIn(0, 10_000)
        val down = downMbps.coerceIn(0, 10_000)
        scope.launch {
            mutate {
                it.copy(settings = it.settings.copy(tcpFastOpen = fastOpen, multipathTcp = multipath, hysteriaUpMbps = up, hysteriaDownMbps = down))
            }
        }
    }

    fun runSpeedTest() {
        if (TunnelRuntime.state.value.status != EngineStatus.Started) {
            message("先连接再测速，避免把本机地址直接发给测速站")
            return
        }
        val url = "https://speed.cloudflare.com/__down?bytes=200000"
        if (!io.github.thethreedays.singboxclient.core.SpeedMath.urlAllowed(url)) return
        scope.launch {
            val rate = withContext(Dispatchers.IO) {
                val started = System.nanoTime()
                val connection = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                try {
                    connection.connectTimeout = 4_000
                    connection.readTimeout = 8_000
                    connection.instanceFollowRedirects = false
                    val bytes = connection.inputStream.use {
                        io.github.thethreedays.singboxclient.subscription.readLimited(it, 2 * 1024 * 1024).size.toLong()
                    }
                    io.github.thethreedays.singboxclient.core.SpeedMath.bytesPerSec(bytes, System.nanoTime() - started)
                } finally {
                    connection.disconnect()
                }
            }
            snapshot.selectedNodeId?.let { throughput[it] = rate }
            message("下行 ${formatBytes(rate)}/s")
        }
    }

    private fun watchNetwork() {
        val manager = appContext.getSystemService(android.net.ConnectivityManager::class.java) ?: return
        val request = android.net.NetworkRequest.Builder()
            .addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        runCatching { manager.requestNetwork(request, object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: android.net.Network, caps: android.net.NetworkCapabilities) {
                if (caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)) return
                val kind = when {
                    caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
                    caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
                    caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
                    else -> "other"
                }
                val previous = lastTransport
                lastTransport = kind
                val trusted = caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_TRUSTED)
                if (!trusted && book.autoConnectUntrusted && TunnelRuntime.state.value.status == EngineStatus.Stopped) {
                    connect()
                }
                if (!io.github.thethreedays.singboxclient.core.NetworkRecovery.switched(previous, kind)) return
                if (TunnelRuntime.state.value.status != EngineStatus.Started) return
                runCatching {
                    TunnelCapture.recover(appContext, snapshot.settings.tunEnabled)
                }
                logs.post(io.github.thethreedays.singboxclient.core.LogLevel.INFO, "网络", "网络切换，正在重连")
            }
        }) }
    }

    fun setTls(fingerprint: String, ech: Boolean, postQuantum: Boolean) {
        if (fingerprint !in io.github.thethreedays.singboxclient.subscription.Protocols.FINGERPRINTS) return
        scope.launch {
            mutate { it.copy(settings = it.settings.copy(utlsFingerprint = fingerprint, ech = ech, postQuantum = postQuantum)) }
        }
    }

    fun setLeakEndpoints(exitUrl: String, stunHost: String, stunPort: Int) {
        if (!io.github.thethreedays.singboxclient.core.LeakCheck.exitUrlAllowed(exitUrl)) {
            message("出口检测只接受 HTTPS，并且不能带账号")
            return
        }
        if (stunHost.isBlank() || stunPort !in 1..65535) {
            message("STUN 地址不对")
            return
        }
        updateBook { it.copy(leakExitUrl = exitUrl.trim(), leakStunHost = stunHost.trim(), leakStunPort = stunPort) }
    }

    fun setChain(ids: List<String>) {
        scope.launch { mutate { current -> current.copy(chain = ids.distinct().filter { id -> current.nodes.any { it.id == id } }) } }
    }

    fun saveGroup(group: PolicyGroup) {
        scope.launch {
            mutate { current ->
                current.copy(groups = current.groups.filter { it.id != group.id } + group)
            }
        }
    }

    fun removeGroup(id: String) {
        scope.launch { mutate { current -> current.copy(groups = current.groups.filter { it.id != id }) } }
    }

    fun saveManual(draft: NodeDraft, replacing: String?) {
        val node = try {
            ManualNode.build(draft)
        } catch (error: Exception) {
            message(safeMessage(error))
            return
        }
        scope.launch {
            mutate { current ->
                val nodes = current.nodes.filter { it.id != replacing && it.id != node.id } + node
                val localId = ProfileEditor.LOCAL_SUBSCRIPTION_ID
                val subscriptions = current.subscriptions.map { sub ->
                    if (replacing == null || sub.id == localId) sub
                    else sub.copy(nodeIds = sub.nodeIds.filter { it != replacing })
                }.toMutableList()
                val index = subscriptions.indexOfFirst { it.id == localId }
                val ids = buildList {
                    if (index >= 0) addAll(subscriptions[index].nodeIds.filter { it != replacing })
                    add(node.id)
                }.distinct()
                if (index >= 0) subscriptions[index] = subscriptions[index].copy(nodeIds = ids)
                else subscriptions += io.github.thethreedays.singboxclient.subscription.StoredSubscription(localId, "手动", nodeIds = ids)
                current.copy(
                    nodes = nodes,
                    subscriptions = subscriptions,
                    chain = current.chain.map { if (it == replacing) node.id else it }.distinct(),
                    groups = current.groups.map { group ->
                        group.copy(
                            nodeIds = group.nodeIds.map { if (it == replacing) node.id else it }.distinct(),
                            activeNodeId = if (group.activeNodeId == replacing) node.id else group.activeNodeId,
                        )
                    },
                )
            }
            message("已保存节点")
        }
    }

    fun draft(id: String): NodeDraft? {
        val node = snapshot.nodes.firstOrNull { it.id == id } ?: return null
        val tuicPassword = if (node.protocol == io.github.thethreedays.singboxclient.subscription.Protocols.TUIC) {
            node.secret.substringAfter(':', "")
        } else {
            ""
        }
        val secret = if (node.protocol == io.github.thethreedays.singboxclient.subscription.Protocols.TUIC) {
            node.secret.substringBefore(':')
        } else {
            node.secret
        }
        return NodeDraft(
            name = node.name,
            protocol = node.protocol,
            server = node.server,
            port = node.port.toString(),
            secret = secret,
            password = tuicPassword,
            method = node.method.orEmpty(),
            network = node.network.orEmpty(),
            path = node.path.orEmpty(),
            host = node.host.orEmpty(),
            sni = node.sni.orEmpty(),
            alpn = node.alpn.orEmpty(),
            flow = node.flow.orEmpty(),
            congestion = node.congestion.orEmpty(),
            tls = node.tls,
            reality = node.realityPublicKey != null,
            realityPublicKey = node.realityPublicKey.orEmpty(),
            realityShortId = node.realityShortId.orEmpty(),
            clientFingerprint = node.clientFingerprint.orEmpty(),
            localAddress = node.localAddress.orEmpty(),
            peerPublicKey = node.peerPublicKey.orEmpty(),
            preSharedKey = node.preSharedKey.orEmpty(),
        )
    }

    fun shareLink(id: String, hideName: Boolean = false): String? {
        if (snapshot.useRawConfig) return null
        if (snapshot.chain.isNotEmpty()) return null
        val node = snapshot.nodes.firstOrNull { it.id == id } ?: return null
        return ShareLinkEncoder.encode(node, hideName)
    }

    fun shareBlockReason(id: String): String? {
        if (snapshot.useRawConfig) return "原始自定义 JSON 不能生成二维码"
        if (snapshot.chain.isNotEmpty()) return "代理链不能生成单个节点的二维码"
        val node = snapshot.nodes.firstOrNull { it.id == id } ?: return "找不到这个节点"
        return ShareLinkEncoder.blockedReason(node)
    }

    fun exportBackup(password: CharArray): ByteArray {
        val plain = io.github.thethreedays.singboxclient.subscription.ProfileCodec.encode(book).toByteArray()
        return io.github.thethreedays.singboxclient.core.BackupCrypto.encrypt(password, plain)
    }

    fun importBackupFile(password: String, file: ByteArray) {
        scope.launch {
            try {
                importBackup(password.toCharArray(), file)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                message(error.message ?: "备份无法使用")
            }
        }
    }

    suspend fun importBackup(password: CharArray, file: ByteArray) {
        val plain = io.github.thethreedays.singboxclient.core.BackupCrypto.decrypt(password, file)
        val restored = io.github.thethreedays.singboxclient.subscription.ProfileCodec.decode(plain.toString(Charsets.UTF_8))
        plain.fill(0)
        book = withContext(Dispatchers.IO) { repository.update { restored } }
        publish()
        syncSchedule()
        message("已恢复配置。规则集文件需要重新下载，面板登录不在备份里")
    }

    fun checkLeaks() {
        if (TunnelRuntime.state.value.status != EngineStatus.Started) {
            message("请先连接再检测。没连接时测到的是本机地址")
            return
        }
        scope.launch {
            states.update { it.copy(busy = true) }
            try {
                val report = LeakProbe(appContext).run(book.leakExitUrl, book.leakStunHost, book.leakStunPort)
                leakState.value = "出口 ${report.exit}\nDNS：${report.dns.summary}\nIPv6：${report.ipv6.summary}\nSTUN：${report.stun.summary}"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                message(safeMessage(error))
            } finally {
                states.update { it.copy(busy = false) }
            }
        }
    }

    fun addProfile(name: String) {
        val trimmed = name.trim().ifBlank { "配置" }.take(32)
        scope.launch {
            book = withContext(Dispatchers.IO) {
                repository.update { current ->
                    val id = java.util.UUID.randomUUID().toString().replace("-", "").take(16)
                    current.copy(profiles = current.profiles + StoredProfile(id, trimmed, ProfileSnapshot()))
                }
            }
            publish()
        }
    }

    fun switchProfile(id: String) {
        if (book.profiles.none { it.id == id } || id == book.activeId) return
        if (TunnelRuntime.state.value.status == EngineStatus.Started || TunnelRuntime.state.value.status == EngineStatus.Starting) {
            disconnect()
        }
        scope.launch {
            book = withContext(Dispatchers.IO) { repository.update { it.copy(activeId = id) } }
            publish()
            syncSchedule()
            message("已切换配置。如果隧道刚才开着，需要重新连接")
        }
    }

    fun deleteProfile(id: String) {
        if (book.profiles.size <= 1) {
            message("至少留下一份配置")
            return
        }
        scope.launch {
            book = withContext(Dispatchers.IO) {
                repository.update { current ->
                    val left = current.profiles.filter { it.id != id }
                    val active = if (current.activeId == id) left.first().id else current.activeId
                    current.copy(profiles = left, activeId = active)
                }
            }
            publish()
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
        val allowed = setOf("proxy", "direct", "block") + snapshot.groups.map { it.tag }
        if (outbound !in allowed) return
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

    fun completeOnboarding() {
        updateBook { it.copy(onboarded = true) }
    }

    fun setAutoConnect(boot: Boolean, untrusted: Boolean) {
        updateBook { it.copy(autoConnectBoot = boot, autoConnectUntrusted = untrusted) }
    }

    fun shouldConnectOnBoot(): Boolean = book.autoConnectBoot

    fun connectOnBoot(onDone: () -> Unit) {
        scope.launch {
            try {
                ready.await()
                if (book.autoConnectBoot) connect()
            } finally {
                onDone()
            }
        }
    }

    fun noteNotificationsDenied() {
        message("通知权限未授予，到期提醒会显示在应用内")
    }

    fun toggleFavorite(id: String) {
        scope.launch {
            mutate { current ->
                val next = if (id in current.favoriteIds) current.favoriteIds - id else current.favoriteIds + id
                current.copy(favoriteIds = next)
            }
        }
    }

    fun togglePin(id: String) {
        scope.launch {
            mutate { current ->
                val next = if (id in current.pinnedNodeIds) current.pinnedNodeIds - id else current.pinnedNodeIds + id
                current.copy(pinnedNodeIds = next)
            }
        }
    }

    fun dedupeNodes() {
        scope.launch {
            var removed = 0
            mutate { current ->
                val (next, count) = NodeDedup.apply(current)
                removed = count
                next
            }
            message(if (removed == 0) "没有重复节点" else "已去掉 $removed 个重复节点")
        }
    }

    fun setGlobalMode(enabled: Boolean) {
        scope.launch {
            mutate { it.copy(settings = it.settings.copy(globalMode = enabled)) }
            applyConfigIfConnected()
        }
    }

    fun setShareLan(enabled: Boolean) {
        scope.launch {
            mutate { it.copy(settings = it.settings.copy(shareLan = enabled)) }
            applyConfigIfConnected()
        }
    }

    fun setTunEnabled(enabled: Boolean) {
        scope.launch {
            val wasConnected = TunnelRuntime.state.value.status == EngineStatus.Started ||
                TunnelRuntime.state.value.status == EngineStatus.Starting
            mutate { it.copy(settings = it.settings.copy(tunEnabled = enabled)) }
            TunnelSignals.publishMode(appContext, enabled)
            if (wasConnected) restartCapture()
        }
    }

    fun activateStrategy(kind: String) {
        val ids = snapshot.nodes.map { it.id }
        if (ids.isEmpty()) {
            message("还没有节点")
            return
        }
        val group = if (kind == PolicyGroup.FALLBACK) StrategyTemplates.fallback(ids) else StrategyTemplates.urltest(ids)
        scope.launch {
            mutate { current ->
                current.copy(
                    groups = current.groups.filter { it.id != group.id } + group,
                    autoSelect = false,
                    activeGroupId = group.id,
                )
            }
            if (TunnelRuntime.state.value.status == EngineStatus.Started) switchLiveOutbound()
        }
    }

    fun lookupExit() {
        // 按钮才会走到这里。未连接时直接拒绝，避免把本机地址发出去。
        if (!ExitLookup.allowed(TunnelRuntime.state.value.status)) {
            message("连接后才能查询出口")
            return
        }
        if (states.value.exitLooking) return
        scope.launch {
            states.update { it.copy(exitLooking = true, exitLookup = null) }
            try {
                val text = withContext(Dispatchers.IO) { ExitLookup.fetch(book.leakExitUrl) }
                states.update { it.copy(exitLookup = text ?: "没有读到") }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                states.update { it.copy(exitLookup = "没有读到") }
            } finally {
                states.update { it.copy(exitLooking = false) }
            }
        }
    }

    fun addCustomRule(match: String, outbound: String) {
        val rule = io.github.thethreedays.singboxclient.subscription.CustomRule(match.trim(), outbound)
        if (!io.github.thethreedays.singboxclient.subscription.CustomRoutes.ruleOk(rule)) {
            message("规则只接受域名或 IP，出站只能是代理、直连或拦截")
            return
        }
        scope.launch { mutate { it.copy(customRules = it.customRules + rule) } }
    }

    fun addConnectionRule(destination: String, outbound: String) {
        val host = ConnectionMatch.hostOf(destination)
        if (host == null) {
            message("这条连接没有可添加的域名或 IP")
            return
        }
        val rule = io.github.thethreedays.singboxclient.subscription.CustomRule(host, outbound)
        if (!io.github.thethreedays.singboxclient.subscription.CustomRoutes.ruleOk(rule)) {
            message("规则只接受域名或 IP，出站只能是代理、直连或拦截")
            return
        }
        if (snapshot.customRules.any { it.match == rule.match && it.outbound == rule.outbound }) {
            message("这条规则已经在了")
            return
        }
        scope.launch {
            mutate { it.copy(customRules = it.customRules + rule) }
            applyConfigIfConnected()
            message(
                when (outbound) {
                    "direct" -> "已加入直连规则"
                    "block" -> "已加入拦截规则"
                    else -> "已加入代理规则"
                },
            )
        }
    }

    fun setSubscriptionFetchMode(mode: String) {
        val next = FetchPolicy.normalize(mode)
        scope.launch {
            mutate { it.copy(settings = it.settings.copy(subscriptionFetchMode = next)) }
            applyConfigIfConnected()
        }
    }

    fun setSubscriptionFetchMode(id: String, mode: String) {
        val next = if (mode.isBlank()) "" else FetchPolicy.normalize(mode)
        scope.launch {
            mutate { current ->
                current.copy(subscriptions = current.subscriptions.map { item ->
                    if (item.id == id) item.copy(fetchMode = next) else item
                })
            }
            applyConfigIfConnected()
        }
    }

    fun setSubscriptionUserAgent(choice: String) {
        val next = FetchPolicy.normalizeUserAgent(choice)
        scope.launch { mutate { it.copy(settings = it.settings.copy(subscriptionUserAgent = next)) } }
    }

    fun setUrlTestUrl(url: String) {
        if (!LatencyEndpoint.allowed(url)) {
            message("延迟探测只接受 HTTPS 地址")
            return
        }
        scope.launch {
            mutate { it.copy(settings = it.settings.copy(urlTestUrl = url.trim())) }
            applyConfigIfConnected()
        }
    }

    fun setDnsUpstream(url: String) {
        if (!DnsUpstream.allowed(url)) {
            message("DNS 只接受 https:// 或 tls://")
            return
        }
        scope.launch {
            mutate { it.copy(settings = it.settings.copy(dnsUpstream = url.trim())) }
            applyConfigIfConnected()
        }
    }

    fun addHost(name: String, address: String) {
        val host = io.github.thethreedays.singboxclient.subscription.HostOverride(name.trim(), address.trim())
        if (!io.github.thethreedays.singboxclient.subscription.CustomRoutes.hostOk(host)) {
            message("主机覆盖需要域名和合法 IP")
            return
        }
        scope.launch { mutate { it.copy(hosts = it.hosts + host) } }
    }

    fun setRawConfig(enabled: Boolean, text: String) {
        if (enabled && io.github.thethreedays.singboxclient.subscription.RawConfig.accept(text) == null) {
            message("原始配置必须是带出站的 JSON，并且不能把 insecure 设为 true")
            return
        }
        scope.launch { mutate { it.copy(useRawConfig = enabled, rawConfig = if (enabled) text else it.rawConfig) } }
    }

    fun exportCrashLog() {
        val file = java.io.File(appContext.noBackupFilesDir, "crash.log")
        if (!file.isFile) {
            message("还没有崩溃记录")
            return
        }
        val text = io.github.thethreedays.singboxclient.core.CrashRedactor.redact(file.readText())
        file.writeText(text)
        message(text.take(180))
    }

    fun uploadWebDav(url: String, password: CharArray) {
        if (!io.github.thethreedays.singboxclient.core.WebDavPayload.urlAllowed(url)) {
            password.fill('\u0000')
            message("WebDAV 只接受 HTTPS，地址里不能带账号")
            return
        }
        scope.launch {
            try {
                val plain = io.github.thethreedays.singboxclient.subscription.ProfileCodec.encode(book).toByteArray()
                val body = io.github.thethreedays.singboxclient.core.WebDavPayload.ciphertext(password, plain)
                plain.fill(0)
                withContext(Dispatchers.IO) {
                    val connection = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                    try {
                        connection.requestMethod = "PUT"
                        connection.instanceFollowRedirects = false
                        connection.connectTimeout = 15_000
                        connection.readTimeout = 20_000
                        connection.doOutput = true
                        connection.setRequestProperty("Content-Type", "application/octet-stream")
                        connection.outputStream.use { it.write(body) }
                        val code = connection.responseCode
                        if (code !in 200..299 && code != 201 && code != 204) {
                            message("WebDAV 没有接受这份加密备份（$code）")
                        } else {
                            message("已上传加密备份")
                        }
                    } finally {
                        connection.disconnect()
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                message(safeMessage(error))
            } finally {
                password.fill('\u0000')
            }
        }
    }

    fun openPanelSite() {
        val origin = panel?.baseUrl
        if (origin.isNullOrBlank() || !origin.startsWith("https://")) {
            message("还没有面板地址")
            return
        }
        val view = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(origin))
        view.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { appContext.startActivity(view) }.onFailure { message("无法打开浏览器") }
    }

    fun importShared(text: String?) {
        if (text == null || !io.github.thethreedays.singboxclient.core.ShareImport.allowed(text)) {
            if (!text.isNullOrBlank()) message("只接受 https、sing-box、clash 和节点链接")
            return
        }
        val trimmed = text.trim()
        val lower = trimmed.lowercase()
        if (lower.startsWith("sing-box://") || lower.startsWith("clash://")) {
            val remote = runCatching {
                android.net.Uri.parse(trimmed).getQueryParameter("url")
            }.getOrNull()
            if (!remote.isNullOrBlank() && remote.startsWith("https://", true)) {
                importUrl(remote)
            } else {
                message("深度链接缺少有效的 HTTPS 订阅地址")
            }
            return
        }
        importText(trimmed)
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
        val manager = appContext.getSystemService(android.os.PowerManager::class.java)
        val hours = snapshot.settings.subscriptionUpdateHours
        val gateHours = if (hours > 0) hours else snapshot.ruleSets.map { it.intervalHours }.filter { it > 0 }.minOrNull() ?: 0
        if (book.powerSaver && gateHours > 0 && manager != null &&
            (manager.isPowerSaveMode || !manager.isInteractive) &&
            !PowerPolicy.shouldRefresh(
                featureEnabled = true,
                powerSaveMode = manager.isPowerSaveMode,
                screenOn = manager.isInteractive,
                intervalHours = gateHours,
                elapsedMs = System.currentTimeMillis() - MaintenanceClock.read(appContext),
            )
        ) {
            logs.post(LogLevel.INFO, "刷新", "省电，这一轮不访问网络")
            return
        }
        var transient: Exception? = null
        if (RefreshPolicy.subscriptionsDue(snapshot.settings.subscriptionUpdateHours)) {
            for (item in snapshot.subscriptions.toList()) {
                val url = item.url ?: continue
                try {
                    when (val result = withContext(Dispatchers.IO) { fetchSubscription(url, item.etag, item.lastModified, item.fetchMode) }) {
                        FetchResult.NotModified -> logs.post(LogLevel.INFO, "订阅", "没有变化")
                        is FetchResult.Updated -> applyBody(
                            subscription = item.copy(etag = result.etag, lastModified = result.lastModified).withUsage(result),
                            body = result.body,
                            announce = false,
                        )
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    // 失败留下这一份订阅原来的节点。不把异常原文写进日志，里面可能有地址。
                    logs.post(LogLevel.WARN, "订阅", safeMessage(error))
                    if (error is IOException) transient = error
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
                if (error is IOException) transient = error
            }
        }
        // 网络失败要让 Worker 重试。先不记刷新时间，否则下一轮会被间隔挡住。
        if (transient != null) throw transient
        MaintenanceClock.mark(appContext)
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
        val bytes = try {
            http.fetchBytes(url)
        } catch (first: Exception) {
            val port = if (TunnelRuntime.state.value.status == EngineStatus.Started) {
                snapshot.settings.shareLanPort.takeIf { it in 1024..65535 } ?: FetchPolicy.LOCAL_PROXY_PORT
            } else {
                null
            }
            if (port != null && http.proxyReachable(port)) {
                http.fetchBytes(url, proxyPort = port)
            } else {
                throw first
            }
        }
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
        panelNotices = account.notices.map { notice ->
            if (notice.body.isBlank()) notice.title else "${notice.title}：${notice.body}"
        }
        io.github.thethreedays.singboxclient.core.ExpiryReminder.message(account.expireAtEpochSec, System.currentTimeMillis() / 1000)?.let { reminder ->
            // 前台 VPN 通知是系统要求的。这里只控制到期这类可关闭的提醒。
            if (book.notificationsEnabled) ExpiryNotifier.show(appContext, reminder)
            // 通知权限可能被拒。到期文案同时放进面板提示，打开应用就能看见。
            if (reminder !in panelNotices) panelNotices = panelNotices + reminder
        }
        rememberSecrets()
        publish()
        if (announce) message("已登录面板")
    }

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
            if (announce) message(parsed.skipReasons.firstOrNull() ?: "没有解析到节点")
            return
        }
        mutate { current ->
            ProfileEditor.upsert(current, subscription, parsed.nodes, System.currentTimeMillis()).first
        }
        if (announce) {
            val skipped = when {
                parsed.skipReasons.isNotEmpty() -> "，${parsed.skipReasons.first()}"
                parsed.skipped > 0 -> "，跳过 ${parsed.skipped} 条"
                else -> ""
            }
            message("已导入 ${parsed.nodes.size} 个节点$skipped")
        } else {
            logs.post(LogLevel.INFO, "订阅", "已更新 ${parsed.nodes.size} 个节点")
        }
    }

    private suspend fun mutate(block: (ProfileSnapshot) -> ProfileSnapshot) {
        if (repository.unreadable) {
            message("本地配置无法解密，已保留原文件。")
            return
        }
        book = withContext(Dispatchers.IO) { repository.update { current -> current.withActive(block(current.active)) } }
        publish()
    }

    private fun updateBook(block: (ProfileBook) -> ProfileBook) {
        scope.launch {
            if (repository.unreadable) {
                message("本地配置无法解密，已保留原文件。")
                return@launch
            }
            book = withContext(Dispatchers.IO) { repository.update(block) }
            publish()
        }
    }

    private suspend fun applyConfigIfConnected() {
        if (TunnelRuntime.state.value.status != EngineStatus.Started) return
        try {
            val config = withContext(Dispatchers.Default) { buildConfig() }
            withContext(Dispatchers.IO) {
                store.write(BlobNames.ACTIVE_CONFIG, config.toByteArray(Charsets.UTF_8))
            }
            // 入站和路由变了，selector 切换不够，按新配置重连。
            TunnelCapture.recover(appContext, snapshot.settings.tunEnabled)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            message(connectFailure(error))
        }
    }

    private suspend fun switchLiveOutbound() {
        try {
            val config = withContext(Dispatchers.Default) { buildConfig() }
            withContext(Dispatchers.IO) {
                store.write(BlobNames.ACTIVE_CONFIG, config.toByteArray(Charsets.UTF_8))
            }
            val outbound = proxyDefault(config)
            val switched = outbound != null &&
                TunnelRuntime.activeEngine?.selectOutbound("proxy", outbound) == true
            if (!switched) {
                // selector 切不过去时整段重连。ACTIVE_CONFIG 已经是新节点，恢复后不会回到旧出口。
                TunnelCapture.recover(appContext, snapshot.settings.tunEnabled)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            message(connectFailure(error))
        }
    }

    private fun proxyDefault(config: String): String? = runCatching {
        val root = kotlinx.serialization.json.Json.parseToJsonElement(config)
            as kotlinx.serialization.json.JsonObject
        val outbounds = root["outbounds"] as kotlinx.serialization.json.JsonArray
        outbounds.map { it as kotlinx.serialization.json.JsonObject }
            .first { (it["tag"] as kotlinx.serialization.json.JsonPrimitive).content == "proxy" }
            .let { (it["default"] as kotlinx.serialization.json.JsonPrimitive).content }
    }.getOrNull()

    private fun connectFailure(error: Exception): String {
        val text = error.message?.trim().orEmpty()
        return if (text.isNotEmpty() && text.length <= 80 && !text.contains("://")) text else "连接失败"
    }

    private fun powerSaveMode(): Boolean {
        val manager = appContext.getSystemService(android.os.PowerManager::class.java)
        return manager?.isPowerSaveMode == true
    }

    private fun screenOn(): Boolean {
        val manager = appContext.getSystemService(android.os.PowerManager::class.java)
        return manager?.isInteractive != false
    }

    private fun configSettings(): UserSettings {
        val settings = snapshot.settings
        // 某条订阅单独要求走代理时，即使全局是仅直连，也要打开回环 mixed。
        if (settings.subscriptionFetchMode == FetchPolicy.DIRECT &&
            FetchPolicy.wantsLocalProxy(settings.subscriptionFetchMode, snapshot.subscriptions.map { it.fetchMode })
        ) {
            return settings.copy(subscriptionFetchMode = FetchPolicy.AUTO)
        }
        return settings
    }

    private suspend fun fetchSubscription(
        url: String,
        etag: String?,
        lastModified: String?,
        overrideMode: String?,
    ): FetchResult {
        val mode = FetchPolicy.resolve(overrideMode, snapshot.settings.subscriptionFetchMode)
        val userAgent = FetchPolicy.userAgent(snapshot.settings.subscriptionUserAgent)
        val port = localProxyPort()
        val tunnelActive = TunnelRuntime.state.value.status == EngineStatus.Started
        val proxyReachable = http.proxyReachable(port)
        val attempts = FetchPolicy.attempts(mode, tunnelActive, proxyReachable)
        if (attempts.isEmpty()) throw SubscriptionParseException("本地代理不可达")
        var last: Exception? = null
        for ((index, attempt) in attempts.withIndex()) {
            try {
                return http.fetch(
                    url,
                    etag,
                    lastModified,
                    userAgent,
                    if (attempt == FetchPolicy.PROXY) port else null,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                last = error
                // 自动模式直连失败才改走代理。最后一次失败就把原因交回去。
                if (index == attempts.lastIndex) throw error
            }
        }
        throw last ?: SubscriptionParseException("订阅无法使用")
    }

    private fun buildConfig(): String {
        val installed = installedRuleSets()
        val interval = PowerPolicy.urltestInterval(book.powerSaver, powerSaveMode())
        val settings = configSettings()
        val key = ConfigGenerator.cacheKey(
            nodes = snapshot.nodes,
            selectedNodeId = snapshot.selectedNodeId,
            autoSelect = snapshot.autoSelect,
            settings = settings,
            ruleSets = installed,
            groups = snapshot.groups,
            chain = snapshot.chain,
            probeInterval = interval,
            customRules = snapshot.customRules,
            hosts = snapshot.hosts,
            rawConfig = snapshot.rawConfig,
            useRawConfig = snapshot.useRawConfig,
            activeGroupId = snapshot.activeGroupId,
        )
        return configCache.getOrBuild(key) {
            ConfigGenerator.generate(
                nodes = snapshot.nodes,
                selectedNodeId = snapshot.selectedNodeId,
                autoSelect = snapshot.autoSelect,
                settings = settings,
                ruleSets = installed,
                groups = snapshot.groups,
                chain = snapshot.chain,
                probeInterval = interval,
                customRules = snapshot.customRules,
                hosts = snapshot.hosts,
                rawConfig = snapshot.rawConfig,
                useRawConfig = snapshot.useRawConfig,
                activeGroupId = snapshot.activeGroupId,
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
            launch {
                var previous = emptyMap<String, TrafficLedger.Counter>()
                engine.connections.collect { list ->
                    connectionState.value = list
                    val current = LinkedHashMap<String, TrafficLedger.Counter>()
                    for (connection in list) {
                        val nodeId = snapshot.nodes.firstOrNull { it.tag == connection.outbound }?.id ?: "other"
                        val soFar = current[nodeId] ?: TrafficLedger.Counter()
                        current[nodeId] = TrafficLedger.Counter(soFar.up + connection.upTotal, soFar.down + connection.downTotal)
                    }
                    val delta = TrafficLedger.diff(previous, current)
                    previous = current
                    if (delta.isNotEmpty()) trafficHistory.record(delta)
                }
            }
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
        TunnelCapture.start(appContext, snapshot.settings.tunEnabled)
    }

    private fun localProxyPort(): Int {
        if (!snapshot.settings.tunEnabled) return FetchPolicy.PROXY_ONLY_PORT
        return snapshot.settings.shareLanPort.takeIf { it in 1024..65535 } ?: FetchPolicy.LOCAL_PROXY_PORT
    }

    private fun proxyEndpoint(settings: UserSettings): String {
        if (settings.tunEnabled) return ""
        val host = if (settings.shareLan) LanAddress.ipv4() ?: "0.0.0.0" else FetchPolicy.LOCAL_PROXY_HOST
        return "$host:${FetchPolicy.PROXY_ONLY_PORT}"
    }

    private suspend fun restartCapture() {
        TunnelCapture.stop(appContext)
        val stopped = withTimeoutOrNull(8_000) {
            TunnelRuntime.state.first { it.status == EngineStatus.Stopped }
        }
        if (stopped == null) {
            message("切换模式超时")
            return
        }
        connect()
    }

    private fun publish(ewma: Map<String, Double> = snapshot.ewmaMs) {
        val engineState = TunnelRuntime.state.value
        val recommended = snapshot.nodes.firstOrNull { it.id == snapshot.recommendedNodeId }
        val current = states.value
        states.value = SessionUiState(
            busy = current.busy,
            loaded = current.loaded,
            testing = current.testing,
            message = current.message,
            diagnosing = current.diagnosing,
            diagnostics = current.diagnostics,
            exitLooking = current.exitLooking,
            exitLookup = current.exitLookup,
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
            appLock = book.appLock,
            secureScreen = book.secureScreen,
            theme = book.theme,
            language = book.language,
            powerSaver = book.powerSaver,
            notificationsEnabled = book.notificationsEnabled,
            webContentBlocking = WebContentBlocking.enabled(snapshot.ruleSets),
            utlsFingerprint = snapshot.settings.utlsFingerprint,
            ech = snapshot.settings.ech,
            postQuantum = snapshot.settings.postQuantum,
            splitDns = snapshot.settings.splitDns,
            tlsFragment = snapshot.settings.tlsFragment,
            recordFragment = snapshot.settings.recordFragment,
            muxPadding = snapshot.settings.muxPadding,
            blockQuic = snapshot.settings.blockQuic,
            portHop = snapshot.settings.portHop,
            tcpFastOpen = snapshot.settings.tcpFastOpen,
            multipathTcp = snapshot.settings.multipathTcp,
            hysteriaUpMbps = snapshot.settings.hysteriaUpMbps,
            hysteriaDownMbps = snapshot.settings.hysteriaDownMbps,
            onboarded = book.onboarded,
            autoConnectBoot = book.autoConnectBoot,
            autoConnectUntrusted = book.autoConnectUntrusted,
            useRawConfig = snapshot.useRawConfig,
            panelNotices = panelNotices,
            alwaysOn = lockdownState.alwaysOn,
            blockWithoutVpn = lockdownState.blockWithoutVpn,
            captivePortal = captivePortal,
            integrityWarnings = integrityWarnings,
            leakExitUrl = book.leakExitUrl,
            leakStunHost = book.leakStunHost,
            leakStunPort = book.leakStunPort,
            profiles = book.profiles.map { ProfileRow(it.id, it.name, it.id == book.activeId) },
            chain = snapshot.chain,
            groups = snapshot.groups.map { GroupRow(it.id, it.name, it.kind, it.nodeIds.size) },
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
                    favorite = node.id in snapshot.favoriteIds,
                    region = io.github.thethreedays.singboxclient.core.NodeCatalog.region(node.name, node.server),
                    latencyMs = ewma[node.id],
                    pinned = node.id in snapshot.pinnedNodeIds,
                    timedOut = node.id in failed,
                    subscription = snapshot.subscriptions.firstOrNull { node.id in it.nodeIds }?.name.orEmpty(),
                )
            },
            subscriptions = snapshot.subscriptions.map { item ->
                SubscriptionRow(
                    id = item.id,
                    name = item.name,
                    detail = "${item.nodeIds.size} 个节点",
                    remote = item.url != null,
                    usedBytes = item.uploadBytes + item.downloadBytes,
                    totalBytes = item.totalBytes,
                    expireEpochSec = item.expireEpochSec,
                    fetchMode = item.fetchMode,
                )
            },
            globalMode = snapshot.settings.globalMode,
            tunEnabled = snapshot.settings.tunEnabled,
            shareLan = snapshot.settings.shareLan,
            shareLanPort = if (snapshot.settings.tunEnabled) snapshot.settings.shareLanPort else FetchPolicy.PROXY_ONLY_PORT,
            proxyEndpoint = proxyEndpoint(snapshot.settings),
            subscriptionFetchMode = snapshot.settings.subscriptionFetchMode,
            subscriptionUserAgent = snapshot.settings.subscriptionUserAgent,
            urlTestUrl = snapshot.settings.urlTestUrl,
            dnsUpstream = snapshot.settings.dnsUpstream,
            activeGroupId = snapshot.activeGroupId,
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
        TunnelSignals.publishMode(appContext, snapshot.settings.tunEnabled)
    }

    private fun portalPresent(): Boolean {
        val manager = appContext.getSystemService(android.net.ConnectivityManager::class.java) ?: return false
        // allNetworks 已弃用，部分系统还会因权限直接抛错。失败时当作没有门户。
        return GuardedCall.orElse(false) {
            manager.allNetworks.any { network ->
                val caps = manager.getNetworkCapabilities(network) ?: return@any false
                io.github.thethreedays.singboxclient.core.CaptivePortal.affected(
                    buildSet {
                        if (caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)) add("CAPTIVE_PORTAL")
                    },
                )
            }
        }
    }

    private fun collectIntegrity(): io.github.thethreedays.singboxclient.core.IntegrityEvidence {
        val actual = GuardedCall.orElse("") { signingSha256() }
        val maps = GuardedCall.orElse("") { java.io.File("/proc/self/maps").readText() }
        val su = GuardedCall.orElse(emptyList()) {
            listOf("/system/bin/su", "/system/xbin/su", "/sbin/su").filter { java.io.File(it).exists() }
        }
        val packages = GuardedCall.orElse(emptyList()) {
            appContext.packageManager.getInstalledPackages(0).map { it.packageName }
        }
        return io.github.thethreedays.singboxclient.core.IntegrityEvidence(
            expectedCertSha256 = io.github.thethreedays.singboxclient.BuildConfig.SIGNING_SHA256,
            actualCertSha256 = actual,
            buildTags = android.os.Build.TAGS.orEmpty(),
            suPaths = su,
            installedPackages = packages,
            mapsText = maps,
        )
    }

    private fun signingSha256(): String {
        val info = if (android.os.Build.VERSION.SDK_INT >= 28) {
            appContext.packageManager.getPackageInfo(
                appContext.packageName,
                android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES,
            )
        } else {
            @Suppress("DEPRECATION")
            appContext.packageManager.getPackageInfo(
                appContext.packageName,
                android.content.pm.PackageManager.GET_SIGNATURES,
            )
        }
        val signatures = if (android.os.Build.VERSION.SDK_INT >= 28) {
            info.signingInfo?.apkContentsSigners
        } else {
            @Suppress("DEPRECATION")
            info.signatures
        }
        val encoded = signatures?.firstOrNull()?.toByteArray() ?: return ""
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(encoded)
        return digest.toHex()
    }

    private fun message(text: String) {
        states.update { it.copy(message = text) }
    }

    private fun safeMessage(error: Throwable): String = when (error) {
        is SubscriptionParseException -> error.message ?: "订阅无法使用"
        is io.github.thethreedays.singboxclient.core.BackupCrypto.Rejected -> error.message ?: "备份无法使用"
        is PanelParseException -> error.message ?: "面板无法使用"
        is SubscriptionTooLargeException -> "订阅太大，已拒绝"
        is UnknownHostException -> "域名无法解析"
        is SSLException -> "证书校验失败"
        else -> "导入失败"
    }
}

private fun StoredSubscription.withUsage(result: FetchResult.Updated): StoredSubscription {
    val usage = result.usage ?: return this
    return copy(
        uploadBytes = usage.uploadBytes,
        downloadBytes = usage.downloadBytes,
        totalBytes = usage.totalBytes,
        expireEpochSec = usage.expireEpochSec,
    )
}

private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

private fun String.fromHex(): ByteArray? {
    if (length % 2 != 0 || isEmpty()) return null
    return runCatching {
        ByteArray(length / 2) { index -> substring(index * 2, index * 2 + 2).toInt(16).toByte() }
    }.getOrNull()
}
