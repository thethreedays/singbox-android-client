package io.github.thethreedays.singboxclient.desktop

import io.github.thethreedays.singboxclient.core.BackupCrypto
import io.github.thethreedays.singboxclient.core.DuressPin
import io.github.thethreedays.singboxclient.core.EngineStatus
import io.github.thethreedays.singboxclient.core.Ewma
import io.github.thethreedays.singboxclient.core.LatencyRunner
import io.github.thethreedays.singboxclient.core.LogLevel
import io.github.thethreedays.singboxclient.core.NodeCatalog
import io.github.thethreedays.singboxclient.core.NodeScore
import io.github.thethreedays.singboxclient.core.NodeSample
import io.github.thethreedays.singboxclient.core.PowerPolicy
import io.github.thethreedays.singboxclient.core.RuleSetCheck
import io.github.thethreedays.singboxclient.core.RuleSetVerdict
import io.github.thethreedays.singboxclient.core.ShareImport
import io.github.thethreedays.singboxclient.core.SpeedMath
import io.github.thethreedays.singboxclient.core.TrafficLedger
import io.github.thethreedays.singboxclient.core.WebDavPayload
import io.github.thethreedays.singboxclient.panel.PanelParseException
import io.github.thethreedays.singboxclient.subscription.BinaryRuleSet
import io.github.thethreedays.singboxclient.subscription.ConfigCache
import io.github.thethreedays.singboxclient.subscription.ConfigGenerator
import io.github.thethreedays.singboxclient.subscription.ConfigPlatform
import io.github.thethreedays.singboxclient.subscription.ConnectionMatch
import io.github.thethreedays.singboxclient.subscription.CustomRule
import io.github.thethreedays.singboxclient.subscription.CustomRoutes
import io.github.thethreedays.singboxclient.subscription.DnsUpstream
import io.github.thethreedays.singboxclient.subscription.FetchPolicy
import io.github.thethreedays.singboxclient.subscription.HostOverride
import io.github.thethreedays.singboxclient.subscription.LatencyEndpoint
import io.github.thethreedays.singboxclient.subscription.ManualNode
import io.github.thethreedays.singboxclient.subscription.NodeDedup
import io.github.thethreedays.singboxclient.subscription.NodeDraft
import io.github.thethreedays.singboxclient.subscription.PolicyGroup
import io.github.thethreedays.singboxclient.subscription.ProfileBook
import io.github.thethreedays.singboxclient.subscription.ProfileCodec
import io.github.thethreedays.singboxclient.subscription.ProfileEditor
import io.github.thethreedays.singboxclient.subscription.ProfileSnapshot
import io.github.thethreedays.singboxclient.subscription.ProxyNode
import io.github.thethreedays.singboxclient.subscription.RawConfig
import io.github.thethreedays.singboxclient.subscription.RuleSetPresets
import io.github.thethreedays.singboxclient.subscription.ShareLinkEncoder
import io.github.thethreedays.singboxclient.subscription.StoredProfile
import io.github.thethreedays.singboxclient.subscription.StoredRuleSet
import io.github.thethreedays.singboxclient.subscription.StoredSubscription
import io.github.thethreedays.singboxclient.subscription.StrategyTemplates
import io.github.thethreedays.singboxclient.subscription.SubscriptionParseException
import io.github.thethreedays.singboxclient.subscription.SubscriptionTextParser
import io.github.thethreedays.singboxclient.subscription.SubscriptionTooLargeException
import io.github.thethreedays.singboxclient.subscription.SubscriptionUrl
import io.github.thethreedays.singboxclient.subscription.UserSettings
import io.github.thethreedays.singboxclient.subscription.WebContentBlocking
import io.github.thethreedays.singboxclient.subscription.WindowsConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import java.io.IOException
import java.net.UnknownHostException
import java.util.UUID
import javax.net.ssl.SSLException

const val AUTO_NODE_ID = "auto"

/**
 * 桌面会话。订阅解析、去重和配置生成直接用 Android 同一套 JVM 模块。
 * 这里只替换存储、核心进程和 Windows 接管方式。
 */
class DesktopSession(
    private val store: DesktopBlobStore = DesktopBlobStore(),
    private val repository: ProfileRepository = ProfileRepository(store),
    private val http: HttpsSubscriptionClient = HttpsSubscriptionClient(),
    private val logs: LogHub = LogHub(200),
    private val rules: RuleSetFiles = RuleSetFiles(),
    private val panelRepository: PanelRepository = PanelRepository(store),
    private val panelHttp: PanelHttp = PanelHttp(),
    private val engine: SingBoxEngine = SingBoxEngine(WindowsHost.findCore()) { },
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val configCache = ConfigCache()
    private var book = ProfileBook()
    private val snapshot: ProfileSnapshot get() = book.active
    private var desktop = DesktopSettings()
    private val trafficHistory = TrafficHistory(store)
    private var failed = emptySet<String>()
    private var testJob: Job? = null
    private var panel: StoredPanel? = null
    private var panelSubscribeUrl: String? = null
    private var panelUsage: String? = null
    private var panelPlanName: String? = null
    private var panelNotices: List<String> = emptyList()
    private val throughput = HashMap<String, Long>()
    private var lastLedger = emptyMap<String, TrafficLedger.Counter>()
    private val states = MutableStateFlow(SessionUiState(busy = true, loaded = false))
    val state: StateFlow<SessionUiState> = states
    val traffic = engine.traffic
    val liveConnections = engine.connections
    val trafficDays get() = trafficHistory.recent
    val logHub: LogHub get() = logs

    init {
        engine.let { /* engine logs wired below */ }
        scope.launch {
            try {
                book = withContext(Dispatchers.IO) { repository.load() }
                panel = withContext(Dispatchers.IO) { panelRepository.load() }
                desktop = loadDesktop()
                rememberSecrets()
                if (repository.unreadable) message("本地配置无法解密，已保留原文件。")
                states.update {
                    it.copy(
                        busy = false,
                        loaded = true,
                        locked = book.appLock && desktop.lockHash.isNotBlank(),
                    )
                }
                publish()
                launch { trafficHistory.warm() }
                watchEngine()
                startMaintenanceLoop()
                panel?.let { stored ->
                    launch {
                        try {
                            refreshPanelAccount(stored, announce = false)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                        }
                    }
                }
                if (book.autoConnectBoot) connect()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                states.update { it.copy(busy = false, loaded = true) }
                message("启动时读取配置失败")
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
                when (val result = withContext(Dispatchers.IO) { fetchSubscription(trimmed, existing?.etag, existing?.lastModified, existing?.fetchMode) }) {
                    FetchResult.NotModified -> message("订阅没有变化")
                    is FetchResult.Updated -> applyBody(
                        StoredSubscription(
                            id = id,
                            name = existing?.name ?: SubscriptionUrl.displayHost(trimmed) ?: "订阅",
                            url = trimmed,
                            etag = result.etag,
                            lastModified = result.lastModified,
                            fetchMode = existing?.fetchMode.orEmpty(),
                        ).withUsage(result),
                        result.body,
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
        val url = ClipboardImport.subscriptionUrl(text)
        if (url != null) importUrl(url) else importText(text)
    }

    fun importText(text: String) {
        scope.launch {
            states.update { it.copy(busy = true, message = null) }
            try {
                applyBody(StoredSubscription(ProfileEditor.LOCAL_SUBSCRIPTION_ID, "本地导入"), text)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                message(safeMessage(error))
            } finally {
                states.update { it.copy(busy = false) }
            }
        }
    }

    fun importShared(text: String?) {
        if (text == null || !ShareImport.allowed(text)) {
            if (!text.isNullOrBlank()) message("只接受 https、sing-box、clash 和节点链接")
            return
        }
        importText(text)
    }

    fun refresh(id: String) {
        snapshot.subscriptions.firstOrNull { it.id == id }?.url?.let(::importUrl)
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
            if (id == AUTO_NODE_ID) mutate { it.copy(autoSelect = true, activeGroupId = null) }
            else mutate { it.copy(autoSelect = false, selectedNodeId = id, activeGroupId = null) }
            if (engine.state.value.status == EngineStatus.Started) switchLiveOutbound()
        }
    }

    fun setFakeIp(enabled: Boolean) { scope.launch { mutate { it.copy(settings = it.settings.copy(fakeIp = enabled)) } } }
    fun setDnsRace(enabled: Boolean) { scope.launch { mutate { it.copy(settings = it.settings.copy(dnsRace = enabled)) } } }

    fun connect() {
        if (!engine.capabilities.libboxLinked) {
            message("还没有官方 sing-box 核心。请按文档放到 core 目录。")
            return
        }
        if (snapshot.nodes.isEmpty() && !snapshot.useRawConfig) {
            message("还没有节点")
            return
        }
        if (desktop.captureMode == DesktopSettings.CAPTURE_TUN && WindowsHost.isWindows() && !WindowsHost.isAdministrator()) {
            message("TUN 全隧道需要以管理员身份运行航道。")
            return
        }
        scope.launch {
            try {
                if (repository.unreadable) {
                    message("本地配置无法解密，已保留原文件。")
                    return@launch
                }
                val config = withContext(Dispatchers.Default) { buildConfig() }
                store.write(BlobNames.ACTIVE_CONFIG, config.toByteArray())
                engine.start(config)
                if (desktop.captureMode == DesktopSettings.CAPTURE_PROXY) {
                    WindowsHost.applySystemProxy(true, WindowsConfig.SYSTEM_PROXY_PORT)
                }
                publish()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                message(connectFailure(error))
                publish()
            }
        }
    }

    fun disconnect() {
        scope.launch {
            engine.stop()
            WindowsHost.applySystemProxy(false, WindowsConfig.SYSTEM_PROXY_PORT)
            store.delete(BlobNames.ACTIVE_CONFIG)
            publish()
        }
    }

    fun consumeMessage() { states.update { it.copy(message = null) } }

    fun testLatency() {
        val nodes = snapshot.nodes
        if (nodes.isEmpty() || states.value.testing) return
        testJob?.cancel()
        testJob = scope.launch {
            states.update { it.copy(testing = true) }
            val probe = LatencyRunner<ProxyNode>(maxConcurrency = PowerPolicy.latencyConcurrency(book.powerSaver, false))
            val core = engine.takeIf { it.capabilities.urlTest && it.state.value.status == EngineStatus.Started }
            val ewma = snapshot.ewmaMs.toMutableMap()
            val failedNow = failed.toMutableSet()
            try {
                probe.probe(nodes) { node ->
                    if (core != null) {
                        try {
                            coreUrlTest(core, node)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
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
                val samples = ewma.map { (id, latency) ->
                    NodeSample(id, latency, loss = if (id in failedNow) 1.0 else 0.0, downBytesPerSec = throughput[id] ?: 0L)
                }
                val recommended = NodeScore.choose(snapshot.recommendedNodeId, samples)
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
        if (hours !in setOf(0, 6, 12, 24)) return
        scope.launch { mutate { it.copy(settings = it.settings.copy(subscriptionUpdateHours = hours)) } }
    }

    fun setAppLock(enabled: Boolean) {
        if (enabled && desktop.lockHash.isBlank()) {
            message("先设置本机解锁密码")
            return
        }
        updateBook { it.copy(appLock = enabled) }
    }

    fun setLockPassword(password: String) {
        if (password.length < 6) {
            message("解锁密码至少 6 位")
            return
        }
        val salt = DuressPin.newSalt()
        val hash = DuressPin.hash(password.toCharArray(), salt)
        desktop = desktop.copy(lockSalt = salt.toHex(), lockHash = hash.toHex())
        scope.launch {
            saveDesktop()
            updateBook { it.copy(appLock = true) }
            message("已打开本机锁。Windows Hello 没有接上，这里用本机密码挡住界面。")
        }
    }

    fun unlock(password: String): Boolean {
        val salt = desktop.lockSalt.fromHex() ?: return false
        val hash = desktop.lockHash.fromHex() ?: return false
        val chars = password.toCharArray()
        val matched = try {
            DuressPin.matches(chars, salt, hash)
        } finally {
            chars.fill('\u0000')
        }
        if (submitDuress(password)) return false
        if (!matched) return false
        states.update { it.copy(locked = false) }
        return true
    }

    fun lockNow() {
        if (book.appLock) states.update { it.copy(locked = true) }
    }

    fun setSecureScreen(enabled: Boolean) = updateBook { it.copy(secureScreen = enabled) }
    fun setTheme(mode: String) { if (mode in setOf("system", "light", "dark")) updateBook { it.copy(theme = mode) } }
    fun setLanguage(mode: String) { if (mode in setOf("system", "zh", "zh-TW", "en", "ja")) updateBook { it.copy(language = mode) } }
    fun setNotificationsEnabled(enabled: Boolean) = updateBook { it.copy(notificationsEnabled = enabled) }
    fun setPowerSaver(enabled: Boolean) = updateBook { it.copy(powerSaver = enabled) }

    fun setCaptureMode(mode: String) {
        if (mode !in DesktopSettings.MODES) return
        desktop = desktop.copy(captureMode = mode)
        scope.launch {
            saveDesktop()
            if (engine.state.value.status == EngineStatus.Started) {
                disconnect()
                message("接管方式已改，请重新连接")
            } else {
                publish()
            }
        }
    }

    fun setWebContentBlocking(enabled: Boolean) {
        scope.launch {
            states.update { it.copy(busy = true, message = null) }
            try {
                if (enabled) {
                    for (preset in WebContentBlocking.missing(snapshot.ruleSets)) {
                        installRuleSet(ProfileEditor.subscriptionIdForUrl(preset.httpsUrl), preset.httpsUrl, preset.outbound, preset.title, preset.tag, null, 24)
                    }
                } else {
                    val managed = WebContentBlocking.managed(snapshot.ruleSets)
                    managed.forEach { rules.delete(it.fileName) }
                    val ids = managed.map { it.id }.toSet()
                    mutate { current -> current.copy(ruleSets = current.ruleSets.filter { it.id !in ids }) }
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
                val node = diagnosticNode()
                val resolved = ArrayList<String>()
                var resolveError: String? = null
                if (node != null) {
                    try {
                        resolved += withContext(Dispatchers.IO) { java.net.InetAddress.getAllByName(node.server).mapNotNull { it.hostAddress } }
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
                if (engine.state.value.status == EngineStatus.Started) {
                    try {
                        leak = LeakProbe().run(book.leakExitUrl, book.leakStunHost, book.leakStunPort)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        leakError = safeMessage(error)
                    }
                }
                val steps = DesktopDiagnostics.evaluate(
                    DiagInput(
                        admin = WindowsHost.isAdministrator() || !WindowsHost.isWindows(),
                        captureMode = desktop.captureMode,
                        corePresent = engine.capabilities.libboxLinked,
                        status = engine.state.value.status,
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
                states.update { it.copy(diagnostics = steps) }
            } finally {
                states.update { it.copy(diagnosing = false) }
            }
        }
    }

    fun setSplitDns(enabled: Boolean) {
        if (enabled && snapshot.ruleSets.none { it.tag == "geosite-cn" && it.fileName != null }) {
            message("先添加并下载中国大陆域名规则集，两边的查询才能分开")
            return
        }
        scope.launch { mutate { it.copy(settings = it.settings.copy(splitDns = enabled)) } }
    }

    fun setTls(fingerprint: String, ech: Boolean, postQuantum: Boolean) {
        scope.launch { mutate { it.copy(settings = it.settings.copy(utlsFingerprint = fingerprint, ech = ech, postQuantum = postQuantum)) } }
    }

    fun setEvasion(fragment: Boolean, record: Boolean, padding: Boolean, quic: Boolean, hop: Boolean) {
        scope.launch {
            mutate {
                it.copy(settings = it.settings.copy(tlsFragment = fragment, recordFragment = record, muxPadding = padding, blockQuic = quic, portHop = hop))
            }
        }
    }

    fun setDuressPin(pin: String) {
        if (!DuressPin.acceptable(pin)) {
            message("胁迫密码是 6 到 12 位数字")
            return
        }
        val salt = DuressPin.newSalt()
        val hash = DuressPin.hash(pin.toCharArray(), salt)
        updateBook { it.copy(duressSalt = salt.toHex(), duressHash = hash.toHex()) }
        message("胁迫密码已保存。输对它会清除数据，不会解锁")
    }

    fun submitDuress(pin: String): Boolean {
        val salt = book.duressSalt.fromHex() ?: return false
        val hash = book.duressHash.fromHex() ?: return false
        val chars = pin.toCharArray()
        val matched = try { DuressPin.matches(chars, salt, hash) } finally { chars.fill('\u0000') }
        if (!matched) return false
        panicWipe()
        return true
    }

    fun panicWipe() {
        scope.launch {
            if (engine.state.value.status != EngineStatus.Stopped) disconnect()
            store.wipe()
            rules.clear()
            book = ProfileBook()
            desktop = DesktopSettings()
            panel = null
            panelSubscribeUrl = null
            publish()
            message("本机的订阅、密钥和流量记录已清除")
        }
    }

    fun setCoreTuning(fastOpen: Boolean, multipath: Boolean, upMbps: Int, downMbps: Int) {
        scope.launch {
            mutate {
                it.copy(settings = it.settings.copy(tcpFastOpen = fastOpen, multipathTcp = multipath, hysteriaUpMbps = upMbps.coerceIn(0, 10_000), hysteriaDownMbps = downMbps.coerceIn(0, 10_000)))
            }
        }
    }

    fun runSpeedTest() {
        if (engine.state.value.status != EngineStatus.Started) {
            message("先连接再测速，避免把本机地址直接发给测速站")
            return
        }
        val url = "https://speed.cloudflare.com/__down?bytes=200000"
        if (!SpeedMath.urlAllowed(url)) return
        scope.launch {
            val rate = withContext(Dispatchers.IO) {
                val started = System.nanoTime()
                val connection = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                try {
                    connection.connectTimeout = 4_000
                    connection.readTimeout = 8_000
                    connection.instanceFollowRedirects = false
                    val bytes = connection.inputStream.use { it.readBytes().size.toLong() }
                    SpeedMath.bytesPerSec(bytes, System.nanoTime() - started)
                } finally {
                    connection.disconnect()
                }
            }
            snapshot.selectedNodeId?.let { throughput[it] = rate }
            message("下行 ${formatBytes(rate)}/s")
        }
    }

    fun setLeakEndpoints(exitUrl: String, stunHost: String, stunPort: Int) {
        updateBook { it.copy(leakExitUrl = exitUrl, leakStunHost = stunHost, leakStunPort = stunPort) }
    }

    fun setChain(ids: List<String>) { scope.launch { mutate { it.copy(chain = ids) } } }
    fun saveGroup(group: PolicyGroup) { scope.launch { mutate { current -> current.copy(groups = current.groups.filter { it.id != group.id } + group) } } }
    fun removeGroup(id: String) { scope.launch { mutate { current -> current.copy(groups = current.groups.filter { it.id != id }) } } }

    fun saveManual(draft: NodeDraft, replacing: String?) {
        val node = try { ManualNode.build(draft) } catch (error: Exception) {
            message(safeMessage(error)); return
        }
        scope.launch {
            mutate { current ->
                val nodes = current.nodes.filter { it.id != replacing && it.id != node.id } + node
                val localId = ProfileEditor.LOCAL_SUBSCRIPTION_ID
                val subscriptions = current.subscriptions.map { sub ->
                    if (replacing == null || sub.id == localId) sub else sub.copy(nodeIds = sub.nodeIds.filter { it != replacing })
                }.toMutableList()
                val index = subscriptions.indexOfFirst { it.id == localId }
                val ids = buildList {
                    if (index >= 0) addAll(subscriptions[index].nodeIds.filter { it != replacing })
                    add(node.id)
                }.distinct()
                if (index >= 0) subscriptions[index] = subscriptions[index].copy(nodeIds = ids)
                else subscriptions += StoredSubscription(localId, "手动", nodeIds = ids)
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

    fun shareLink(id: String): String? = snapshot.nodes.firstOrNull { it.id == id }?.let(ShareLinkEncoder::encode)

    fun exportBackup(password: CharArray): ByteArray {
        val plain = ProfileCodec.encode(book).toByteArray()
        return BackupCrypto.encrypt(password, plain)
    }

    fun importBackup(password: CharArray, file: ByteArray) {
        scope.launch {
            try {
                val plain = BackupCrypto.decrypt(password, file)
                val restored = ProfileCodec.decode(plain.toString(Charsets.UTF_8))
                plain.fill(0)
                book = withContext(Dispatchers.IO) { repository.update { restored } }
                publish()
                message("已恢复配置。规则集文件需要重新下载，面板登录不在备份里")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                message(error.message ?: "备份无法使用")
            } finally {
                password.fill('\u0000')
            }
        }
    }

    fun checkLeaks() {
        if (engine.state.value.status != EngineStatus.Started) {
            message("请先连接再检测。没连接时测到的是本机地址")
            return
        }
        scope.launch {
            states.update { it.copy(busy = true) }
            try {
                val report = LeakProbe().run(book.leakExitUrl, book.leakStunHost, book.leakStunPort)
                states.update { it.copy(leakReport = "出口 ${report.exit}\nDNS：${report.dns.summary}\nIPv6：${report.ipv6.summary}\nSTUN：${report.stun.summary}") }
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
                    current.copy(profiles = current.profiles + StoredProfile(UUID.randomUUID().toString().replace("-", "").take(16), trimmed, ProfileSnapshot()))
                }
            }
            publish()
        }
    }

    fun switchProfile(id: String) {
        if (book.profiles.none { it.id == id } || id == book.activeId) return
        if (engine.state.value.status == EngineStatus.Started || engine.state.value.status == EngineStatus.Starting) disconnect()
        scope.launch {
            book = withContext(Dispatchers.IO) { repository.update { it.copy(activeId = id) } }
            publish()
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
                installRuleSet(ProfileEditor.subscriptionIdForUrl(url.trim()), url.trim(), outbound, title, tag, pin?.trim()?.ifBlank { null }, 24)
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
        addRuleSet(preset.httpsUrl, preset.outbound, preset.title, preset.tag, null)
    }

    fun removeRuleSet(id: String) {
        scope.launch {
            val existing = snapshot.ruleSets.firstOrNull { it.id == id } ?: return@launch
            rules.delete(existing.fileName)
            mutate { current -> current.copy(ruleSets = current.ruleSets.filter { it.id != id }) }
        }
    }

    fun setRuleOutbound(id: String, outbound: String) {
        val allowed = setOf("proxy", "direct", "block") + snapshot.groups.map { it.tag }
        if (outbound !in allowed) return
        scope.launch { mutate { current -> current.copy(ruleSets = current.ruleSets.map { if (it.id == id) it.copy(outbound = outbound) else it }) } }
    }

    fun closeLiveConnection(id: String) {
        scope.launch {
            if (!engine.closeConnection(id)) message("当前没有可以关闭连接的核心")
        }
    }

    fun loginPanel(baseUrl: String, email: String, password: String) {
        scope.launch {
            states.update { it.copy(busy = true, message = null) }
            try {
                val origin = PanelUrls.origin(baseUrl)
                val login = panelHttp.login(origin, email.trim(), password)
                val stored = StoredPanel(baseUrl = origin, authData = login.authData, email = email.trim())
                panelRepository.save(stored)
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
            panelRepository.clear()
            publish()
            message("已退出面板。服务端令牌可能要等它自己过期")
        }
    }

    fun completeOnboarding() = updateBook { it.copy(onboarded = true) }

    fun setAutoConnect(boot: Boolean) {
        updateBook { it.copy(autoConnectBoot = boot) }
        WindowsHost.setAutostart(boot, autostartCommand())
    }

    fun toggleFavorite(id: String) {
        scope.launch { mutate { current -> current.copy(favoriteIds = if (id in current.favoriteIds) current.favoriteIds - id else current.favoriteIds + id) } }
    }

    fun togglePin(id: String) {
        scope.launch { mutate { current -> current.copy(pinnedNodeIds = if (id in current.pinnedNodeIds) current.pinnedNodeIds - id else current.pinnedNodeIds + id) } }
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

    fun activateStrategy(kind: String) {
        val ids = snapshot.nodes.map { it.id }
        if (ids.isEmpty()) {
            message("还没有节点")
            return
        }
        val group = if (kind == PolicyGroup.FALLBACK) StrategyTemplates.fallback(ids) else StrategyTemplates.urltest(ids)
        scope.launch {
            mutate { current -> current.copy(groups = current.groups.filter { it.id != group.id } + group, autoSelect = false, activeGroupId = group.id) }
            if (engine.state.value.status == EngineStatus.Started) switchLiveOutbound()
        }
    }

    fun lookupExit() {
        if (!ExitLookup.allowed(engine.state.value.status)) {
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
        val rule = CustomRule(match.trim(), outbound)
        if (!CustomRoutes.ruleOk(rule)) {
            message("规则只接受域名或 IP，出站只能是代理、直连或拦截")
            return
        }
        scope.launch { mutate { it.copy(customRules = it.customRules + rule) } }
    }

    fun addConnectionRule(destination: String, outbound: String) {
        val host = ConnectionMatch.hostOf(destination) ?: run {
            message("这条连接没有可添加的域名或 IP"); return
        }
        val rule = CustomRule(host, outbound)
        if (!CustomRoutes.ruleOk(rule)) {
            message("规则只接受域名或 IP，出站只能是代理、直连或拦截"); return
        }
        if (snapshot.customRules.any { it.match == rule.match && it.outbound == rule.outbound }) {
            message("这条规则已经在了"); return
        }
        scope.launch {
            mutate { it.copy(customRules = it.customRules + rule) }
            applyConfigIfConnected()
            message(when (outbound) { "direct" -> "已加入直连规则"; "block" -> "已加入拦截规则"; else -> "已加入代理规则" })
        }
    }

    fun setSubscriptionFetchMode(mode: String) {
        scope.launch {
            mutate { it.copy(settings = it.settings.copy(subscriptionFetchMode = FetchPolicy.normalize(mode))) }
            applyConfigIfConnected()
        }
    }

    fun setSubscriptionFetchMode(id: String, mode: String) {
        val next = if (mode.isBlank()) "" else FetchPolicy.normalize(mode)
        scope.launch {
            mutate { current -> current.copy(subscriptions = current.subscriptions.map { if (it.id == id) it.copy(fetchMode = next) else it }) }
            applyConfigIfConnected()
        }
    }

    fun setSubscriptionUserAgent(choice: String) {
        scope.launch { mutate { it.copy(settings = it.settings.copy(subscriptionUserAgent = FetchPolicy.normalizeUserAgent(choice))) } }
    }

    fun setUrlTestUrl(url: String) {
        if (!LatencyEndpoint.allowed(url)) {
            message("延迟探测只接受 HTTPS 地址"); return
        }
        scope.launch {
            mutate { it.copy(settings = it.settings.copy(urlTestUrl = url.trim())) }
            applyConfigIfConnected()
        }
    }

    fun setDnsUpstream(url: String) {
        if (!DnsUpstream.allowed(url)) {
            message("DNS 只接受 https:// 或 tls://"); return
        }
        scope.launch {
            mutate { it.copy(settings = it.settings.copy(dnsUpstream = url.trim())) }
            applyConfigIfConnected()
        }
    }

    fun addHost(name: String, address: String) {
        val host = HostOverride(name.trim(), address.trim())
        if (!CustomRoutes.hostOk(host)) {
            message("主机覆盖需要域名和合法 IP"); return
        }
        scope.launch { mutate { it.copy(hosts = it.hosts + host) } }
    }

    fun setRawConfig(enabled: Boolean, text: String) {
        if (enabled && RawConfig.accept(text) == null) {
            message("原始配置必须是带出站的 JSON，并且不能把 insecure 设为 true"); return
        }
        scope.launch { mutate { it.copy(useRawConfig = enabled, rawConfig = if (enabled) text else it.rawConfig) } }
    }

    fun uploadWebDav(url: String, password: CharArray) {
        if (!WebDavPayload.urlAllowed(url)) {
            password.fill('\u0000')
            message("WebDAV 只接受 HTTPS，地址里不能带账号")
            return
        }
        scope.launch {
            try {
                val plain = ProfileCodec.encode(book).toByteArray()
                val body = WebDavPayload.ciphertext(password, plain)
                plain.fill(0)
                withContext(Dispatchers.IO) {
                    val connection = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                    try {
                        connection.requestMethod = "PUT"
                        connection.connectTimeout = 15_000
                        connection.readTimeout = 20_000
                        connection.doOutput = true
                        connection.setRequestProperty("Content-Type", "application/octet-stream")
                        connection.outputStream.use { it.write(body) }
                        val code = connection.responseCode
                        message(if (code in 200..299 || code == 201 || code == 204) "已上传加密备份" else "WebDAV 没有接受这份加密备份（$code）")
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

    fun importPanelSubscription() {
        val url = panelSubscribeUrl
        if (url.isNullOrBlank()) { message("还没有订阅地址"); return }
        importUrl(url)
    }

    fun panelOrigin(): String? = panel?.baseUrl

    fun clearLogs() { logs.clear(); publish() }

    fun exportLogs(): String = logs.export(LogLevel.DEBUG, "")

    private fun diagnosticNode(): ProxyNode? {
        val id = if (snapshot.autoSelect) snapshot.recommendedNodeId else snapshot.selectedNodeId
        return snapshot.nodes.firstOrNull { it.id == id } ?: snapshot.nodes.firstOrNull()
    }

    private suspend fun fetchSubscription(url: String, etag: String?, lastModified: String?, overrideMode: String?): FetchResult {
        val mode = FetchPolicy.resolve(overrideMode, snapshot.settings.subscriptionFetchMode)
        val userAgent = FetchPolicy.userAgent(snapshot.settings.subscriptionUserAgent)
        val port = snapshot.settings.shareLanPort.takeIf { it in 1024..65535 } ?: FetchPolicy.LOCAL_PROXY_PORT
        val tunnelActive = engine.state.value.status == EngineStatus.Started
        val proxyReachable = http.proxyReachable(port)
        val attempts = FetchPolicy.attempts(mode, tunnelActive, proxyReachable)
        if (attempts.isEmpty()) throw SubscriptionParseException("本地代理不可达")
        var last: Exception? = null
        for ((index, attempt) in attempts.withIndex()) {
            try {
                return http.fetch(url, etag, lastModified, userAgent, if (attempt == FetchPolicy.PROXY) port else null)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                last = error
                if (index == attempts.lastIndex) throw error
            }
        }
        throw last ?: SubscriptionParseException("订阅无法使用")
    }

    private fun buildConfig(): String {
        val installed = installedRuleSets()
        val interval = PowerPolicy.urltestInterval(book.powerSaver, false)
        val settings = configSettings()
        val key = ConfigGenerator.cacheKey(
            snapshot.nodes, snapshot.selectedNodeId, snapshot.autoSelect, settings, installed, snapshot.groups, snapshot.chain,
            interval, snapshot.customRules, snapshot.hosts, snapshot.rawConfig, snapshot.useRawConfig, snapshot.activeGroupId, ConfigPlatform.WINDOWS,
        ) + desktop.captureMode
        return configCache.getOrBuild(key) {
            val generated = ConfigGenerator.generate(
                snapshot.nodes, snapshot.selectedNodeId, snapshot.autoSelect, settings, installed, snapshot.groups, snapshot.chain,
                interval, snapshot.customRules, snapshot.hosts, snapshot.rawConfig, snapshot.useRawConfig, snapshot.activeGroupId, ConfigPlatform.WINDOWS,
            )
            if (desktop.captureMode == DesktopSettings.CAPTURE_PROXY) WindowsConfig.asSystemProxy(generated) else generated
        }
    }

    private fun configSettings(): UserSettings {
        val settings = snapshot.settings
        if (settings.subscriptionFetchMode == FetchPolicy.DIRECT &&
            FetchPolicy.wantsLocalProxy(settings.subscriptionFetchMode, snapshot.subscriptions.map { it.fetchMode })
        ) {
            return settings.copy(subscriptionFetchMode = FetchPolicy.AUTO)
        }
        return settings
    }

    private fun installedRuleSets(): List<BinaryRuleSet> = snapshot.ruleSets.mapNotNull { item ->
        val name = item.fileName ?: return@mapNotNull null
        val file = rules.file(name)
        if (!file.isFile) return@mapNotNull null
        runCatching { BinaryRuleSet(item.tag, item.httpsUrl, item.outbound, file.absolutePath) }.getOrNull()
    }

    private suspend fun applyBody(subscription: StoredSubscription, body: String, announce: Boolean = true) {
        val parsed = try {
            withContext(Dispatchers.Default) { SubscriptionTextParser.parse(body) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (announce) message(safeMessage(error)) else logs.post(LogLevel.WARN, "订阅", safeMessage(error))
            return
        }
        if (parsed.nodes.isEmpty()) {
            if (announce) message(parsed.skipReasons.firstOrNull() ?: "没有解析到节点")
            return
        }
        mutate { current -> ProfileEditor.upsert(current, subscription, parsed.nodes, System.currentTimeMillis()).first }
        if (announce) {
            val skipped = when {
                parsed.skipReasons.isNotEmpty() -> "，${parsed.skipReasons.first()}"
                parsed.skipped > 0 -> "，跳过 ${parsed.skipped} 条"
                else -> ""
            }
            message("已导入 ${parsed.nodes.size} 个节点$skipped")
        }
    }

    private suspend fun mutate(block: (ProfileSnapshot) -> ProfileSnapshot) {
        if (repository.unreadable) {
            message("本地配置无法解密，已保留原文件。"); return
        }
        book = withContext(Dispatchers.IO) { repository.update { current -> current.withActive(block(current.active)) } }
        publish()
    }

    private fun updateBook(block: (ProfileBook) -> ProfileBook) {
        scope.launch {
            if (repository.unreadable) {
                message("本地配置无法解密，已保留原文件。"); return@launch
            }
            book = withContext(Dispatchers.IO) { repository.update(block) }
            publish()
        }
    }

    private suspend fun applyConfigIfConnected() {
        if (engine.state.value.status != EngineStatus.Started) return
        try {
            val config = withContext(Dispatchers.Default) { buildConfig() }
            store.write(BlobNames.ACTIVE_CONFIG, config.toByteArray())
            engine.reload(config)
            publish()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            message(connectFailure(error))
        }
    }

    private suspend fun switchLiveOutbound() {
        try {
            val config = withContext(Dispatchers.Default) { buildConfig() }
            store.write(BlobNames.ACTIVE_CONFIG, config.toByteArray())
            val outbound = proxyDefault(config)
            val switched = outbound != null && engine.selectOutbound("proxy", outbound)
            if (!switched) engine.reload(config)
            publish()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            message(connectFailure(error))
        }
    }

    private fun proxyDefault(config: String): String? = runCatching {
        val root = kotlinx.serialization.json.Json.parseToJsonElement(config) as kotlinx.serialization.json.JsonObject
        val outbounds = root["outbounds"] as kotlinx.serialization.json.JsonArray
        outbounds.map { it as kotlinx.serialization.json.JsonObject }
            .first { (it["tag"] as kotlinx.serialization.json.JsonPrimitive).content == "proxy" }
            .let { (it["default"] as kotlinx.serialization.json.JsonPrimitive).content }
    }.getOrNull()

    private suspend fun installRuleSet(id: String, url: String, outbound: String, title: String, tag: String, pin: String?, intervalHours: Int) {
        SubscriptionUrl.check(url)
        val bytes = http.fetchBytes(url)
        when (val verdict = RuleSetCheck.decide(bytes, pin)) {
            is RuleSetVerdict.Rejected -> message(verdict.reason)
            is RuleSetVerdict.Accepted -> {
                val fileName = "$id.srs"
                rules.write(fileName, bytes)
                mutate { current ->
                    current.copy(
                        ruleSets = current.ruleSets.filter { it.id != id } + StoredRuleSet(
                            id, safeTag(tag, id), title.ifBlank { SubscriptionUrl.displayHost(url) ?: "规则集" }, url, outbound, pin, verdict.sha256, intervalHours, System.currentTimeMillis(), fileName,
                        ),
                    )
                }
            }
        }
    }

    private suspend fun refreshPanelAccount(stored: StoredPanel, announce: Boolean) {
        val account = panelHttp.account(stored.baseUrl, stored.authData)
        panelSubscribeUrl = account.subscribeUrl
        val usage = "${formatBytes(account.uploadBytes + account.downloadBytes)} / ${formatBytes(account.totalBytes)}"
        val expiry = account.expireAtEpochSec?.let { java.time.Instant.ofEpochSecond(it).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString() }
        panelUsage = if (expiry == null) usage else "$usage · 到期 $expiry"
        panelPlanName = account.planName
        panelNotices = account.notices.map { if (it.body.isBlank()) it.title else "${it.title}：${it.body}" }
        publish()
        if (announce) message("已登录面板")
    }

    private fun watchEngine() {
        scope.launch { engine.state.collect { publish() } }
        scope.launch {
            engine.connections.collect { rows ->
                val current = rows.associate { row ->
                    val node = snapshot.nodes.firstOrNull { it.tag == row.outbound }?.id ?: row.outbound
                    node to TrafficLedger.Counter(row.upTotal, row.downTotal)
                }
                val delta = TrafficLedger.diff(lastLedger, current)
                lastLedger = current
                if (delta.isNotEmpty()) trafficHistory.record(delta)
            }
        }
    }

    private fun startMaintenanceLoop() {
        scope.launch {
            while (true) {
                delay(30 * 60_000L)
                runCatching { runMaintenance() }
            }
        }
    }

    private suspend fun runMaintenance() {
        val hours = snapshot.settings.subscriptionUpdateHours
        if (hours <= 0) return
        for (item in snapshot.subscriptions.toList()) {
            val url = item.url ?: continue
            try {
                when (val result = fetchSubscription(url, item.etag, item.lastModified, item.fetchMode)) {
                    FetchResult.NotModified -> logs.post(LogLevel.INFO, "订阅", "没有变化")
                    is FetchResult.Updated -> applyBody(item.copy(etag = result.etag, lastModified = result.lastModified).withUsage(result), result.body, announce = false)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                logs.post(LogLevel.WARN, "订阅", "刷新失败，留下旧节点")
            }
        }
    }

    private suspend fun loadDesktop(): DesktopSettings {
        val bytes = store.read(BlobNames.DESKTOP) ?: return DesktopSettings()
        return runCatching { DesktopSettingsCodec.decode(bytes.toString(Charsets.UTF_8)) }.getOrDefault(DesktopSettings())
    }

    private suspend fun saveDesktop() {
        store.write(BlobNames.DESKTOP, DesktopSettingsCodec.encode(desktop).toByteArray())
    }

    private fun rememberSecrets() {
        logs.setSecrets(snapshot.nodes.map { it.secret } + snapshot.subscriptions.mapNotNull { it.url })
    }

    private fun autostartCommand(): String {
        val exe = ProcessHandle.current().info().command().orElse("Hangxian.exe")
        return "\"$exe\""
    }

    private fun publish(ewma: Map<String, Double> = snapshot.ewmaMs) {
        val engineState = engine.state.value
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
            leakReport = current.leakReport,
            locked = current.locked,
            corePresent = engine.capabilities.libboxLinked,
            trafficAvailable = engine.capabilities.traffic,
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
            useRawConfig = snapshot.useRawConfig,
            panelNotices = panelNotices,
            admin = WindowsHost.isAdministrator(),
            captureMode = desktop.captureMode,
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
                    region = NodeCatalog.region(node.name, node.server),
                    latencyMs = ewma[node.id],
                    pinned = node.id in snapshot.pinnedNodeIds,
                    timedOut = node.id in failed,
                    subscription = snapshot.subscriptions.firstOrNull { node.id in it.nodeIds }?.name.orEmpty(),
                )
            },
            subscriptions = snapshot.subscriptions.map { item ->
                SubscriptionRow(item.id, item.name, "${item.nodeIds.size} 个节点", item.url != null, item.uploadBytes + item.downloadBytes, item.totalBytes, item.expireEpochSec, item.fetchMode)
            },
            globalMode = snapshot.settings.globalMode,
            shareLan = snapshot.settings.shareLan,
            shareLanPort = snapshot.settings.shareLanPort,
            lanAddress = LanAddress.ipv4(),
            subscriptionFetchMode = snapshot.settings.subscriptionFetchMode,
            subscriptionUserAgent = snapshot.settings.subscriptionUserAgent,
            urlTestUrl = snapshot.settings.urlTestUrl,
            dnsUpstream = snapshot.settings.dnsUpstream,
            activeGroupId = snapshot.activeGroupId,
            ruleSets = snapshot.ruleSets.map { RuleSetRow(it.id, it.title, it.outbound, it.observedSha256?.take(12)?.let { hash -> "SHA-256 $hash…" } ?: "尚未校验") },
            panelEmail = panel?.email,
            panelPlan = panelPlanName,
            panelUsage = panelUsage,
            customRules = snapshot.customRules.map { it.match to it.outbound },
            hosts = snapshot.hosts.map { it.name to it.address },
            rawConfig = snapshot.rawConfig,
            logLines = logs.snapshot().map { "${it.level} ${it.source} ${it.message}" },
        )
        rememberSecrets()
    }

    private fun connectFailure(error: Exception): String {
        val text = error.message?.trim().orEmpty()
        return if (text.isNotEmpty() && text.length <= 80 && !text.contains("://")) text else "连接失败"
    }

    private fun message(text: String) { states.update { it.copy(message = text) } }

    private fun safeMessage(error: Throwable): String = when (error) {
        is SubscriptionParseException -> error.message ?: "订阅无法使用"
        is BackupCrypto.Rejected -> error.message ?: "备份无法使用"
        is PanelParseException -> error.message ?: "面板无法使用"
        is SubscriptionTooLargeException -> "订阅太大，已拒绝"
        is UnknownHostException -> "域名无法解析"
        is SSLException -> "证书校验失败"
        else -> error.message?.takeIf { it.length <= 80 && !it.contains("://") } ?: "导入失败"
    }

    private suspend fun coreUrlTest(engine: SingBoxEngine, node: ProxyNode): Long = coroutineScope {
        val started = System.currentTimeMillis()
        val waiter = async {
            withTimeout(5_000) { engine.urlTestResults.first { it.tag == node.tag && it.testedAtEpochMs >= started } }
        }
        yield()
        if (!engine.urlTest(node.tag)) {
            waiter.cancel()
            throw IOException("urltest")
        }
        waiter.await().delayMs.toLong()
    }

    private fun safeTag(tag: String, id: String): String {
        val cleaned = tag.filter { it.isLetterOrDigit() || it == '_' || it == '-' }.take(32)
        return cleaned.ifBlank { "r" + id.take(8) }
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var value = bytes.toDouble() / 1024.0
        var unit = units[0]
        for (name in units) {
            unit = name
            if (value < 1024) break
            value /= 1024.0
        }
        return String.format("%.1f %s", value, unit)
    }
}

private fun StoredSubscription.withUsage(result: FetchResult.Updated): StoredSubscription {
    val usage = result.usage ?: return this
    return copy(uploadBytes = usage.uploadBytes, downloadBytes = usage.downloadBytes, totalBytes = usage.totalBytes, expireEpochSec = usage.expireEpochSec)
}

private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
private fun String.fromHex(): ByteArray? {
    if (length % 2 != 0 || isEmpty()) return null
    return runCatching { ByteArray(length / 2) { index -> substring(index * 2, index * 2 + 2).toInt(16).toByte() } }.getOrNull()
}
