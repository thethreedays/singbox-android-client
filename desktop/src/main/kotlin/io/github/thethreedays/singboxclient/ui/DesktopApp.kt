package io.github.thethreedays.singboxclient.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import io.github.thethreedays.singboxclient.core.EngineStatus
import io.github.thethreedays.singboxclient.core.LatencyScale
import io.github.thethreedays.singboxclient.core.LatencyTier
import io.github.thethreedays.singboxclient.desktop.AUTO_NODE_ID
import io.github.thethreedays.singboxclient.desktop.DesktopSession
import io.github.thethreedays.singboxclient.desktop.DesktopSettings
import io.github.thethreedays.singboxclient.desktop.DiagLevel
import io.github.thethreedays.singboxclient.desktop.NodeRow
import io.github.thethreedays.singboxclient.desktop.SessionUiState
import io.github.thethreedays.singboxclient.subscription.DnsUpstream
import io.github.thethreedays.singboxclient.subscription.FetchPolicy
import io.github.thethreedays.singboxclient.subscription.LatencyEndpoint
import io.github.thethreedays.singboxclient.subscription.NodeDraft
import io.github.thethreedays.singboxclient.subscription.PolicyGroup
import io.github.thethreedays.singboxclient.subscription.Protocols
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.io.File

private enum class Tab(val zh: String, val en: String) {
    Home("首页", "Home"),
    Subscriptions("订阅", "Subs"),
    Nodes("节点", "Nodes"),
    Traffic("流量", "Traffic"),
    More("更多", "More"),
}

@Composable
fun DesktopApp(session: DesktopSession) {
    val state by session.state.collectAsState()
    val lang = resolveLang(state.language)
    HangxianTheme(state.theme) {
        CompositionLocalProvider(LocalLang provides lang) {
            val snackbar = remember { SnackbarHostState() }
            LaunchedEffect(state.message) {
                val message = state.message ?: return@LaunchedEffect
                snackbar.showSnackbar(UiText.display(lang, message))
                session.consumeMessage()
            }
            when {
                !state.loaded -> Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
                state.locked -> LockScreen(session)
                !state.onboarded -> Onboarding(session)
                else -> MainPane(session, state, snackbar)
            }
        }
    }
}

@Composable
private fun LockScreen(session: DesktopSession) {
    var password by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(32.dp), verticalArrangement = Arrangement.Center) {
        Text(phrase("航道"), style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(12.dp))
        Text(phrase("输入本机解锁密码"), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(password, { password = it }, label = { Text(phrase("密码")) }, singleLine = true)
        Spacer(Modifier.height(16.dp))
        Primary(phrase("解锁")) { session.unlock(password) }
    }
}

@Composable
private fun Onboarding(session: DesktopSession) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(32.dp), verticalArrangement = Arrangement.Center) {
        Text(phrase("航道"), style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(12.dp))
        Text(phrase("默认全隧道、加密 DNS、订阅加密存储。没有遥测。"))
        Spacer(Modifier.height(8.dp))
        Text(phrase("Windows 上 TUN 需要管理员。系统代理不是默认，因为它拦不住所有程序。"), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(20.dp))
        Primary(phrase("开始使用")) { session.completeOnboarding() }
    }
}

@Composable
private fun MainPane(session: DesktopSession, state: SessionUiState, snackbar: SnackbarHostState) {
    var tab by remember { mutableIntStateOf(0) }
    var page by remember { mutableStateOf<String?>(null) }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        Row(Modifier.padding(padding).fillMaxSize()) {
            Column(
                Modifier.width(96.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceContainerLow).padding(vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Tab.entries.forEachIndexed { index, item ->
                    val selected = tab == index && page == null
                    Column(
                        Modifier.clip(RoundedCornerShape(16.dp)).clickable { tab = index; page = null }.padding(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.clip(RoundedCornerShape(12.dp)).background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent).padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(tx(item.zh, item.en), color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxHeight()) {
                when (page) {
                    "settings" -> SettingsPage(session, state) { page = null }
                    "advanced" -> AdvancedPage(session, state) { page = "settings" }
                    "diagnostics" -> DiagnosticsPage(session, state) { page = "settings" }
                    "rules" -> RulesPage(session, state) { page = "advanced" }
                    "security" -> SecurityPage(session, state) { page = "advanced" }
                    "logs" -> LogsPage(session, state) { page = null }
                    "panel" -> PanelPage(session, state) { page = null }
                    "profiles" -> ProfilesPage(session, state) { page = null }
                    "backup" -> BackupPage(session) { page = null }
                    "manual" -> ManualPage(session) { page = null }
                    else -> when (Tab.entries[tab]) {
                        Tab.Home -> HomePage(session, state)
                        Tab.Subscriptions -> SubscriptionsPage(session, state)
                        Tab.Nodes -> NodesPage(session, state) { page = "manual" }
                        Tab.Traffic -> TrafficPage(session, state)
                        Tab.More -> MorePage(state, onOpen = { page = it })
                    }
                }
            }
        }
    }
}

@Composable
private fun HomePage(session: DesktopSession, state: SessionUiState) {
    val connected = state.status == EngineStatus.Started || state.status == EngineStatus.Starting
    val selected = state.nodes.firstOrNull { it.selected }
    val current = when {
        state.activeGroupId != null -> state.groups.firstOrNull { it.id == state.activeGroupId }?.name ?: phrase("策略组")
        state.autoSelect -> phrase("自动选择") + (state.recommendedName?.let { " · $it" } ?: "")
        else -> selected?.name ?: phrase("未选择节点")
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(phrase("航道"), style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(20.dp))
        Box(Modifier.size(168.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                drawCircle(color = if (connected) Color(0xFFA8DCC9) else Color(0xFFDFEBE5), style = Stroke(width = 10.dp.toPx()))
            }
            Box(
                Modifier.size(88.dp).clip(CircleShape).background(if (connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer).clickable {
                    if (connected) session.disconnect() else session.connect()
                },
                contentAlignment = Alignment.Center,
            ) {
                Text(if (connected) phrase("断开") else phrase("连接"), color = if (connected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(if (connected) phrase("保护中") else phrase("未连接"), style = MaterialTheme.typography.titleLarge)
        Text(state.statusDetail ?: current, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(16.dp))
        CardBlock {
            Text(current, style = MaterialTheme.typography.titleMedium)
            Text(if (state.corePresent) phrase("已找到官方核心") else phrase("还没有官方 sing-box 核心"), color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (state.captureMode == DesktopSettings.CAPTURE_TUN && !state.admin) {
                Text(phrase("TUN 需要以管理员身份运行"), color = MaterialTheme.colorScheme.tertiary)
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip(phrase("规则"), !state.globalMode) { session.setGlobalMode(false) }
            Chip(phrase("全局"), state.globalMode) { session.setGlobalMode(true) }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Primary(if (connected) phrase("断开") else phrase("连接")) { if (connected) session.disconnect() else session.connect() }
            Secondary(phrase("自动选择")) { session.select(AUTO_NODE_ID) }
        }
        Spacer(Modifier.height(12.dp))
        Secondary(phrase("查询出口")) { session.lookupExit() }
        state.exitLookup?.let { Text(it, modifier = Modifier.padding(top = 8.dp)) }
    }
}

@Composable
private fun SubscriptionsPage(session: DesktopSession, state: SessionUiState) {
    var url by remember { mutableStateOf("") }
    var paste by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(phrase("订阅"), style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(url, { url = it }, modifier = Modifier.fillMaxWidth(), label = { Text(phrase("HTTPS 订阅地址")) })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Primary(phrase("导入")) { session.importUrl(url) }
            Secondary(phrase("从剪贴板导入")) {
                val text = clipboardText()
                if (text != null) session.importClipboard(text)
            }
        }
        OutlinedTextField(paste, { paste = it }, modifier = Modifier.fillMaxWidth(), label = { Text(phrase("粘贴分享链接或配置")) }, minLines = 3)
        Secondary(phrase("导入文本")) { session.importText(paste) }
        state.subscriptions.forEach { item ->
            CardBlock {
                Text(item.name, style = MaterialTheme.typography.titleMedium)
                Text(item.detail, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (item.totalBytes > 0) {
                    val ratio = (item.usedBytes.toFloat() / item.totalBytes.toFloat()).coerceIn(0f, 1f)
                    Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                        Box(Modifier.fillMaxWidth(ratio).height(8.dp).background(MaterialTheme.colorScheme.primary))
                    }
                    Text("${item.usedBytes} / ${item.totalBytes}")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (item.remote) Secondary(phrase("刷新")) { session.refresh(item.id) }
                    Secondary(phrase("删除")) { session.delete(item.id) }
                }
            }
        }
    }
}

@Composable
private fun NodesPage(session: DesktopSession, state: SessionUiState, onManual: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var sortLatency by remember { mutableStateOf(false) }
    var hideTimeout by remember { mutableStateOf(false) }
    val visible = state.nodes.filter { node ->
        (query.isBlank() || node.name.contains(query, true) || node.region.contains(query, true)) && (!hideTimeout || !node.timedOut)
    }.let { rows ->
        val pinned = rows.filter { it.pinned }
        val rest = rows.filter { !it.pinned }.let { if (sortLatency) it.sortedWith(compareBy<NodeRow> { it.timedOut }.thenBy { it.latencyMs ?: Double.MAX_VALUE }) else it }
        pinned + rest
    }
    Column(Modifier.fillMaxSize().padding(24.dp)) {
        Text(phrase("节点"), style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth(), label = { Text(phrase("搜索")) })
        Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Secondary(phrase("测试延迟")) { session.testLatency() }
            Secondary(phrase("去重")) { session.dedupeNodes() }
            Secondary(phrase("手动节点")) { onManual() }
            Chip(phrase("按延迟"), sortLatency) { sortLatency = !sortLatency }
            Chip(phrase("隐藏超时"), hideTimeout) { hideTimeout = !hideTimeout }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Secondary(phrase("自动最快")) { session.activateStrategy(PolicyGroup.URLTEST) }
            Secondary(phrase("故障转移")) { session.activateStrategy(PolicyGroup.FALLBACK) }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            visible.forEach { node -> NodeCard(session, node) }
        }
    }
}

@Composable
private fun NodeCard(session: DesktopSession, node: NodeRow) {
    val tier = LatencyScale.tier(node.latencyMs, node.timedOut)
    val color = when (tier) {
        LatencyTier.Good -> MaterialTheme.colorScheme.primary
        LatencyTier.Fair -> MaterialTheme.colorScheme.tertiary
        LatencyTier.Bad -> MaterialTheme.colorScheme.error
        LatencyTier.Unknown -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    CardBlock(selected = node.selected) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f).clickable { session.select(node.id) }) {
                Text((if (node.pinned) "📌 " else "") + node.name, style = MaterialTheme.typography.titleMedium)
                Text("${node.protocol} · ${node.region} · ${node.subscription}", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(node.latencyLabel, color = color)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Secondary(if (node.favorite) phrase("取消收藏") else phrase("收藏")) { session.toggleFavorite(node.id) }
            Secondary(if (node.pinned) phrase("取消置顶") else phrase("置顶")) { session.togglePin(node.id) }
        }
    }
}

@Composable
private fun TrafficPage(session: DesktopSession, state: SessionUiState) {
    val traffic by session.traffic.collectAsState()
    val connections by session.liveConnections.collectAsState()
    val days by session.trafficDays.collectAsState()
    val up = remember { mutableStateListOf<Float>() }
    val down = remember { mutableStateListOf<Float>() }
    LaunchedEffect(traffic) {
        up.add(traffic.upBytesPerSec.toFloat()); down.add(traffic.downBytesPerSec.toFloat())
        if (up.size > 60) { up.removeAt(0); down.removeAt(0) }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(phrase("流量"), style = MaterialTheme.typography.headlineSmall)
        if (!state.trafficAvailable) Text(phrase("没有核心时这里没有实时数据。"), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("↑ ${traffic.upBytesPerSec} B/s   ↓ ${traffic.downBytesPerSec} B/s")
        Canvas(Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
            fun path(values: List<Float>, color: Color) {
                if (values.size < 2) return
                val max = (values.maxOrNull() ?: 1f).coerceAtLeast(1f)
                for (i in 1 until values.size) {
                    val x1 = size.width * (i - 1) / (values.size - 1)
                    val x2 = size.width * i / (values.size - 1)
                    val y1 = size.height - size.height * (values[i - 1] / max)
                    val y2 = size.height - size.height * (values[i] / max)
                    drawLine(color, androidx.compose.ui.geometry.Offset(x1, y1), androidx.compose.ui.geometry.Offset(x2, y2), strokeWidth = 3f)
                }
            }
            path(up, Color(0xFF32675C))
            path(down, Color(0xFF8C5E25))
        }
        Text(phrase("最近 7 天"), style = MaterialTheme.typography.titleMedium)
        days.forEach { (day, counters) ->
            val total = counters.values.sumOf { it.up + it.down }
            Text("$day  $total B")
        }
        Text(phrase("活动连接"), style = MaterialTheme.typography.titleMedium)
        connections.forEach { row ->
            CardBlock {
                Text(row.destination)
                Text("${row.outbound} · ${row.network} · ${row.rule}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Secondary(phrase("直连")) { session.addConnectionRule(row.destination, "direct") }
                    Secondary(phrase("代理")) { session.addConnectionRule(row.destination, "proxy") }
                    Secondary(phrase("拦截")) { session.addConnectionRule(row.destination, "block") }
                    Secondary(phrase("关闭")) { session.closeLiveConnection(row.id) }
                }
            }
        }
    }
}

@Composable
private fun MorePage(state: SessionUiState, onOpen: (String) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(phrase("更多"), style = MaterialTheme.typography.headlineSmall)
        MoreRow(phrase("设置")) { onOpen("settings") }
        MoreRow(phrase("连接诊断")) { onOpen("diagnostics") }
        MoreRow(phrase("日志")) { onOpen("logs") }
        MoreRow(phrase("面板")) { onOpen("panel") }
        MoreRow(phrase("多配置")) { onOpen("profiles") }
        MoreRow(phrase("加密备份")) { onOpen("backup") }
        MoreRow(phrase("规则集")) { onOpen("rules") }
        MoreRow(phrase("安全")) { onOpen("security") }
        state.panelNotices.forEach { Text(it, color = MaterialTheme.colorScheme.tertiary) }
    }
}

@Composable
private fun SettingsPage(session: DesktopSession, state: SessionUiState, onBack: () -> Unit) {
    var lockPassword by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Back(onBack)
        Text(phrase("设置"), style = MaterialTheme.typography.headlineSmall)
        Text(phrase("连接与安全"), style = MaterialTheme.typography.titleMedium)
        Toggle(phrase("应用锁"), phrase("打开窗口前要本机密码。隧道不因此停掉。"), state.appLock, session::setAppLock)
        OutlinedTextField(lockPassword, { lockPassword = it }, label = { Text(phrase("设置解锁密码")) })
        Secondary(phrase("保存解锁密码")) { session.setLockPassword(lockPassword) }
        Toggle(phrase("开机启动并连接"), phrase("写入当前用户的启动项。默认关闭。"), state.autoConnectBoot) { session.setAutoConnect(it) }
        Text(phrase("接管方式"), style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("TUN", state.captureMode == DesktopSettings.CAPTURE_TUN) { session.setCaptureMode(DesktopSettings.CAPTURE_TUN) }
            Chip(phrase("系统代理"), state.captureMode == DesktopSettings.CAPTURE_PROXY) { session.setCaptureMode(DesktopSettings.CAPTURE_PROXY) }
        }
        Text(phrase("通用"), style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("system" to "跟随系统", "zh" to "简体中文", "zh-TW" to "繁體中文", "en" to "English", "ja" to "日本語").forEach { (id, label) ->
                Chip(label, state.language == id) { session.setLanguage(id) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip(phrase("跟随系统"), state.theme == "system") { session.setTheme("system") }
            Chip(phrase("浅色"), state.theme == "light") { session.setTheme("light") }
            Chip(phrase("深色"), state.theme == "dark") { session.setTheme("dark") }
        }
        Toggle(phrase("省电"), phrase("降低探测并发，拉长 urltest 间隔。"), state.powerSaver, session::setPowerSaver)
        Toggle(phrase("通知"), phrase("关闭后不再发起到期提醒。"), state.notificationsEnabled, session::setNotificationsEnabled)
        Text(phrase("订阅更新"), style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0, 6, 12, 24).forEach { hours -> Chip(if (hours == 0) phrase("关闭") else "${hours}h", state.subscriptionUpdateHours == hours) { session.setSubscriptionInterval(hours) } }
        }
        MoreRow(phrase("高级设置")) { /* parent handles via More; keep a local jump */ }
        Secondary(phrase("打开高级设置")) { session.consumeMessage() }
        Text(phrase("高级设置请从更多页的设置进入后，使用下面的入口。"), color = MaterialTheme.colorScheme.onSurfaceVariant)
        // 设置页自己再挂高级入口，避免用户找不到。
        AdvancedInline(session, state)
    }
}

@Composable
private fun AdvancedInline(session: DesktopSession, state: SessionUiState) {
    Toggle(phrase("FakeIP"), phrase("默认关闭。"), state.fakeIp, session::setFakeIp)
    Toggle(phrase("DNS 竞速"), phrase("两条加密 DNS 同时问。"), state.dnsRace, session::setDnsRace)
    Toggle(phrase("分流 DNS"), phrase("需要本地 geosite-cn。"), state.splitDns, session::setSplitDns)
    Toggle(phrase("Web 内容拦截"), phrase("广告、恶意软件和钓鱼。"), state.webContentBlocking, session::setWebContentBlocking)
    Toggle(phrase("局域网共享"), phrase("默认关闭。打开后同一网络的设备可以把代理指过来。"), state.shareLan, session::setShareLan)
    if (state.shareLan) Text("${state.lanAddress ?: "-"}:${state.shareLanPort}")
    Text(phrase("订阅拉取"))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip(phrase("自动"), state.subscriptionFetchMode == FetchPolicy.AUTO) { session.setSubscriptionFetchMode(FetchPolicy.AUTO) }
        Chip(phrase("仅直连"), state.subscriptionFetchMode == FetchPolicy.DIRECT) { session.setSubscriptionFetchMode(FetchPolicy.DIRECT) }
        Chip(phrase("仅代理"), state.subscriptionFetchMode == FetchPolicy.PROXY) { session.setSubscriptionFetchMode(FetchPolicy.PROXY) }
    }
    Text("User-Agent")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip("Hangxian", state.subscriptionUserAgent == FetchPolicy.UA_DEFAULT) { session.setSubscriptionUserAgent(FetchPolicy.UA_DEFAULT) }
        Chip("sing-box", state.subscriptionUserAgent == FetchPolicy.UA_SINGBOX) { session.setSubscriptionUserAgent(FetchPolicy.UA_SINGBOX) }
        Chip("clash-meta", state.subscriptionUserAgent == FetchPolicy.UA_CLASH) { session.setSubscriptionUserAgent(FetchPolicy.UA_CLASH) }
    }
    var urlTest by remember(state.urlTestUrl) { mutableStateOf(state.urlTestUrl) }
    OutlinedTextField(urlTest, { urlTest = it }, label = { Text(phrase("延迟探测地址")) }, modifier = Modifier.fillMaxWidth())
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Secondary("Google") { session.setUrlTestUrl(LatencyEndpoint.GOOGLE) }
        Secondary("Cloudflare") { session.setUrlTestUrl(LatencyEndpoint.CLOUDFLARE) }
        Secondary(phrase("保存探测地址")) { session.setUrlTestUrl(urlTest) }
    }
    var dns by remember(state.dnsUpstream) { mutableStateOf(state.dnsUpstream) }
    OutlinedTextField(dns, { dns = it }, label = { Text("DNS") }, modifier = Modifier.fillMaxWidth())
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Secondary("Cloudflare") { session.setDnsUpstream(DnsUpstream.CLOUDFLARE) }
        Secondary("Quad9") { session.setDnsUpstream(DnsUpstream.QUAD9) }
        Secondary(phrase("保存 DNS")) { session.setDnsUpstream(dns) }
    }
    Text("TLS")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Protocols.FINGERPRINTS.take(6).forEach { fp -> Chip(fp, state.utlsFingerprint == fp) { session.setTls(fp, state.ech, state.postQuantum) } }
    }
    Toggle("ECH", phrase("默认关闭。"), state.ech) { session.setTls(state.utlsFingerprint, it, state.postQuantum) }
    Toggle(phrase("后量子曲线"), phrase("默认打开。"), state.postQuantum) { session.setTls(state.utlsFingerprint, state.ech, it) }
    Toggle(phrase("TLS 分片"), phrase("默认关闭。"), state.tlsFragment) { session.setEvasion(it, state.recordFragment, state.muxPadding, state.blockQuic, state.portHop) }
    Toggle(phrase("阻断 QUIC"), phrase("默认关闭。"), state.blockQuic) { session.setEvasion(state.tlsFragment, state.recordFragment, state.muxPadding, it, state.portHop) }
}

@Composable
private fun AdvancedPage(session: DesktopSession, state: SessionUiState, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
        Back(onBack)
        AdvancedInline(session, state)
    }
}

@Composable
private fun DiagnosticsPage(session: DesktopSession, state: SessionUiState, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Back(onBack)
        Text(phrase("连接诊断"), style = MaterialTheme.typography.headlineSmall)
        Primary(phrase("重新检查")) { session.runDiagnostics() }
        state.diagnostics.forEach { step ->
            val color = when (step.level) {
                DiagLevel.Pass -> MaterialTheme.colorScheme.primary
                DiagLevel.Warn -> MaterialTheme.colorScheme.tertiary
                DiagLevel.Fail -> MaterialTheme.colorScheme.error
            }
            CardBlock {
                Text(step.title, color = color, style = MaterialTheme.typography.titleMedium)
                Text(step.reason)
            }
        }
        Secondary(phrase("泄漏自检")) { session.checkLeaks() }
        state.leakReport?.let { Text(it) }
        Secondary(phrase("测速")) { session.runSpeedTest() }
    }
}

@Composable
private fun RulesPage(session: DesktopSession, state: SessionUiState, onBack: () -> Unit) {
    var url by remember { mutableStateOf("") }
    var rule by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Back(onBack)
        Text(phrase("规则集"), style = MaterialTheme.typography.headlineSmall)
        Text(phrase("建议不会自动启用。直连只在你添加之后生效，而且流量仍然先进入隧道。"), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Secondary(phrase("大陆域名")) { session.addPreset(0) }
            Secondary(phrase("大陆 IP")) { session.addPreset(1) }
            Secondary(phrase("广告")) { session.addPreset(2) }
        }
        OutlinedTextField(url, { url = it }, label = { Text("HTTPS .srs") }, modifier = Modifier.fillMaxWidth())
        Secondary(phrase("添加规则集")) { session.addRuleSet(url, "proxy", "规则集", "custom", null) }
        state.ruleSets.forEach { item ->
            CardBlock {
                Text(item.title)
                Text("${item.outbound} · ${item.detail}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Secondary(phrase("删除")) { session.removeRuleSet(item.id) }
            }
        }
        OutlinedTextField(rule, { rule = it }, label = { Text(phrase("自定义规则")) })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Secondary(phrase("直连")) { session.addCustomRule(rule, "direct") }
            Secondary(phrase("代理")) { session.addCustomRule(rule, "proxy") }
            Secondary(phrase("拦截")) { session.addCustomRule(rule, "block") }
        }
        state.customRules.forEach { Text("${it.first} → ${it.second}") }
        OutlinedTextField(host, { host = it }, label = { Text(phrase("主机")) })
        OutlinedTextField(address, { address = it }, label = { Text("IP") })
        Secondary(phrase("添加主机覆盖")) { session.addHost(host, address) }
    }
}

@Composable
private fun SecurityPage(session: DesktopSession, state: SessionUiState, onBack: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Back(onBack)
        Text(phrase("安全"), style = MaterialTheme.typography.headlineSmall)
        Text(phrase("这些默认是开着的，而且没有开关：全隧道、DNS 劫持、加密 DNS、IPv6 进隧道、订阅加密存储、禁止明文日志和禁止备份。速度不能换掉它们。"))
        OutlinedTextField(pin, { pin = it }, label = { Text(phrase("胁迫密码")) })
        Secondary(phrase("保存胁迫密码")) { session.setDuressPin(pin) }
        Secondary(phrase("紧急清除")) { session.panicWipe() }
        Text(if (state.admin) phrase("当前是管理员") else phrase("当前不是管理员"), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun LogsPage(session: DesktopSession, state: SessionUiState, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp)) {
        Back(onBack)
        Text(phrase("日志"), style = MaterialTheme.typography.headlineSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Secondary(phrase("清空")) { session.clearLogs() }
            Secondary(phrase("导出")) {
                val file = pickSave("hangxian-logs.txt") ?: return@Secondary
                file.writeText(session.exportLogs())
            }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(top = 8.dp)) {
            state.logLines.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun PanelPage(session: DesktopSession, state: SessionUiState, onBack: () -> Unit) {
    var base by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Back(onBack)
        Text(phrase("面板"), style = MaterialTheme.typography.headlineSmall)
        if (state.panelEmail != null) {
            Text(state.panelEmail)
            state.panelPlan?.let { Text(it) }
            state.panelUsage?.let { Text(it) }
            Secondary(phrase("导入面板订阅")) { session.importPanelSubscription() }
            Secondary(phrase("退出")) { session.logoutPanel() }
        } else {
            OutlinedTextField(base, { base = it }, label = { Text(phrase("面板地址")) }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(email, { email = it }, label = { Text(phrase("邮箱")) }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(password, { password = it }, label = { Text(phrase("密码")) }, modifier = Modifier.fillMaxWidth())
            Primary(phrase("登录")) { session.loginPanel(base, email, password) }
        }
    }
}

@Composable
private fun ProfilesPage(session: DesktopSession, state: SessionUiState, onBack: () -> Unit) {
    var name by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Back(onBack)
        Text(phrase("多配置"), style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(name, { name = it }, label = { Text(phrase("新配置名称")) })
        Secondary(phrase("添加")) { session.addProfile(name) }
        state.profiles.forEach { profile ->
            CardBlock(selected = profile.active) {
                Text(profile.name)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Secondary(phrase("切换")) { session.switchProfile(profile.id) }
                    Secondary(phrase("删除")) { session.deleteProfile(profile.id) }
                }
            }
        }
    }
}

@Composable
private fun BackupPage(session: DesktopSession, onBack: () -> Unit) {
    var password by remember { mutableStateOf("") }
    var webdav by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Back(onBack)
        Text(phrase("加密备份"), style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(password, { password = it }, label = { Text(phrase("备份密码")) })
        Secondary(phrase("导出")) {
            val file = pickSave("hangxian-backup.hxb") ?: return@Secondary
            file.writeBytes(session.exportBackup(password.toCharArray()))
        }
        Secondary(phrase("导入")) {
            val file = pickOpen() ?: return@Secondary
            session.importBackup(password.toCharArray(), file.readBytes())
        }
        OutlinedTextField(webdav, { webdav = it }, label = { Text("WebDAV HTTPS") }, modifier = Modifier.fillMaxWidth())
        Secondary(phrase("上传加密备份")) { session.uploadWebDav(webdav, password.toCharArray()) }
    }
}

@Composable
private fun ManualPage(session: DesktopSession, onBack: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var server by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("443") }
    var secret by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Back(onBack)
        Text(phrase("手动节点"), style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(name, { name = it }, label = { Text(phrase("名称")) })
        OutlinedTextField(server, { server = it }, label = { Text(phrase("服务器")) })
        OutlinedTextField(port, { port = it }, label = { Text(phrase("端口")) })
        OutlinedTextField(secret, { secret = it }, label = { Text("UUID") })
        Primary(phrase("保存")) {
            session.saveManual(NodeDraft(name = name, protocol = Protocols.VLESS, server = server, port = port, secret = secret, tls = true), null)
        }
    }
}

@Composable private fun CardBlock(selected: Boolean = false, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .border(1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        content = { content() },
    )
}

@Composable private fun Primary(text: String, onClick: () -> Unit) {
    Button(onClick, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary), shape = RoundedCornerShape(50)) { Text(text) }
}

@Composable private fun Secondary(text: String, onClick: () -> Unit) {
    Button(onClick, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer), shape = RoundedCornerShape(50)) { Text(text) }
}

@Composable private fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(50)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
    ) { Text(text) }
}

@Composable private fun Toggle(title: String, detail: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked, onChecked, colors = SwitchDefaults.colors(checkedTrackColor = MaterialTheme.colorScheme.primary))
    }
}

@Composable private fun MoreRow(title: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest).clickable(onClick = onClick).padding(16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) { Text(title); Text("›") }
}

@Composable private fun Back(onClick: () -> Unit) {
    Secondary(phrase("返回"), onClick)
    Spacer(Modifier.height(8.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Spacer(Modifier.height(8.dp))
}

private fun clipboardText(): String? = runCatching {
    Toolkit.getDefaultToolkit().systemClipboard.getData(DataFlavor.stringFlavor) as? String
}.getOrNull()

private fun pickOpen(): File? {
    val dialog = FileDialog(null as Frame?, "打开", FileDialog.LOAD)
    dialog.isVisible = true
    val file = dialog.file ?: return null
    return File(dialog.directory, file)
}

private fun pickSave(name: String): File? {
    val dialog = FileDialog(null as Frame?, "保存", FileDialog.SAVE)
    dialog.file = name
    dialog.isVisible = true
    val file = dialog.file ?: return null
    return File(dialog.directory, file)
}
