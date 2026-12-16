package io.github.thethreedays.singboxclient.ui

import android.content.Intent
import androidx.fragment.app.FragmentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.thethreedays.singboxclient.core.LiveConnection
import io.github.thethreedays.singboxclient.core.LogLevel
import io.github.thethreedays.singboxclient.core.LogRecord
import io.github.thethreedays.singboxclient.core.TrafficLedger
import io.github.thethreedays.singboxclient.core.TrafficSample
import io.github.thethreedays.singboxclient.session.NodeRow
import io.github.thethreedays.singboxclient.session.SessionController
import io.github.thethreedays.singboxclient.session.SessionUiState
import io.github.thethreedays.singboxclient.subscription.RuleSetPresets
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.sample

@Composable
fun MoreScreen(
    state: SessionUiState,
    session: SessionController,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var page by remember { mutableStateOf("menu") }
    var editing by remember { mutableStateOf<String?>(null) }
    var shareId by remember { mutableStateOf<String?>(null) }
    when (page) {
        "logs" -> LogScreen(session, state.appLock, Modifier.fillMaxSize().then(modifier)) { page = "menu" }
        "rules" -> RuleSetScreen(state, session, modifier) { page = "menu" }
        "panel" -> PanelScreen(state, session, state.appLock, modifier) { page = "menu" }
        "leak" -> LeakScreen(session, state, modifier) { page = "menu" }
        "chain" -> ChainScreen(state, session, modifier) { page = "menu" }
        "groups" -> GroupScreen(state, session, modifier) { page = "menu" }
        "profiles" -> ProfileScreen(state, session, modifier) { page = "menu" }
        "backup" -> BackupScreen(session, modifier) { page = "menu" }
        "editor" -> NodeEditor(session, editing, modifier) { page = "menu" }
        "share" -> shareId?.let { QrShare(session, it, modifier) { page = "menu" } }
        "security" -> SecurityScreen(session, state, modifier) { page = "menu" }
        "speed" -> PerformanceScreen(session, state, modifier) { page = "menu" }
        "daily" -> DailyScreen(session, state, modifier) { page = "menu" }
        "scan" -> QrScan(
            onText = { text ->
                session.importText(text)
                page = "menu"
            },
        ) { page = "menu" }
        else -> {
            val shareable = state.nodes.take(8)
            MoreMenu(
                entries = listOf(
                    tx("日志", "Logs") to { page = "logs" },
                    tx("规则集", "Rule sets") to { page = "rules" },
                    tx("机场面板", "Panel") to { page = "panel" },
                    tx("安全", "Security") to { page = "security" },
                    tx("性能", "Performance") to { page = "speed" },
                    tx("日常", "Daily") to { page = "daily" },
                    tx("泄漏自检", "Leak check") to { page = "leak" },
                    tx("链式代理", "Chain") to { page = "chain" },
                    tx("策略组", "Groups") to { page = "groups" },
                    tx("多配置", "Profiles") to { page = "profiles" },
                    tx("手动添加节点", "Add node") to { editing = null; page = "editor" },
                    tx("扫描二维码", "Scan QR") to { page = "scan" },
                    tx("加密备份", "Encrypted backup") to { page = "backup" },
                    tx("设置", "Settings") to onOpenSettings,
                ),
                shareNames = shareable.map { tx("分享 ${it.name}", "Share ${it.name}") },
                onShare = { index ->
                    shareId = shareable[index].id
                    page = "share"
                },
                modifier = modifier,
            )
        }
    }
}

@Composable
internal fun MoreMenu(
    entries: List<Pair<String, () -> Unit>>,
    shareNames: List<String>,
    onShare: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(tx("更多", "More"), style = MaterialTheme.typography.headlineSmall)
        MenuGroup(entries)
        if (shareNames.isNotEmpty()) {
            MenuGroup(shareNames.mapIndexed { index, name -> name to { onShare(index) } })
        }
    }
}

@Composable
fun TrafficScreen(session: SessionController, state: SessionUiState, modifier: Modifier = Modifier) {
    // 流量一秒钟变一次。单独收集，不放进整个界面状态，否则首页和节点列表也会跟着重组。
    val traffic by session.traffic.collectAsStateWithLifecycle()
    val connections by session.liveConnections.collectAsStateWithLifecycle()
    ProtectWindow(secret = true)
    TrafficPage(
        traffic = traffic,
        connections = connections,
        trafficAvailable = state.trafficAvailable,
        onClose = session::closeLiveConnection,
        history = { TrafficHistoryList(session, state, Modifier) },
        modifier = modifier,
    )
}

@Composable
internal fun TrafficPage(
    traffic: TrafficSample,
    connections: List<LiveConnection>,
    trafficAvailable: Boolean,
    onClose: (String) -> Unit,
    modifier: Modifier = Modifier,
    history: @Composable () -> Unit = {},
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("流量", style = MaterialTheme.typography.headlineSmall)
        }
        item { SpeedCard(traffic) }
        if (!trafficAvailable) {
            item { SupportText("没有链接 libbox 时这里没有实时数据。不会去建一个空隧道凑数。") }
        }
        items(connections, key = { it.id }) { connection ->
            ConnectionRow(connection) { onClose(connection.id) }
        }
        item { history() }
    }
}

@Composable
private fun SpeedCard(sample: TrafficSample) {
    GroupCard(contentPadding = PaddingValues(16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            SpeedFigure("↑", formatRate(sample.upBytesPerSec), MaterialTheme.colorScheme.primary, Modifier.weight(1f))
            SpeedFigure("↓", formatRate(sample.downBytesPerSec), MaterialTheme.colorScheme.secondary, Modifier.weight(1f))
        }
        Text(
            "累计 ↑ ${formatBytes(sample.upTotal)}  ↓ ${formatBytes(sample.downTotal)}",
            modifier = Modifier.padding(top = 12.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SpeedFigure(mark: String, value: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(mark, style = MaterialTheme.typography.titleMedium, color = color)
        Text(value, style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
private fun ConnectionRow(connection: LiveConnection, onClose: () -> Unit) {
    GroupCard {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("${connection.network} · ${connection.outbound}", style = MaterialTheme.typography.titleSmall)
                Text(connection.destination, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = onClose) { Text("关闭") }
        }
    }
}

@Composable
internal fun HistorySection(
    days: List<Pair<Long, Map<String, TrafficLedger.Counter>>>,
    nodes: List<NodeRow>,
    modifier: Modifier = Modifier,
) {
    if (days.isEmpty()) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tx("最近几天", "Recent days"), style = MaterialTheme.typography.titleMedium)
        GroupCard(contentPadding = PaddingValues(16.dp)) {
            days.forEach { (day, amounts) ->
                val up = amounts.values.sumOf { it.up }
                val down = amounts.values.sumOf { it.down }
                Text("$day  ↑ ${formatBytes(up)}  ↓ ${formatBytes(down)}", style = MaterialTheme.typography.titleSmall)
                amounts.entries.take(3).forEach { (id, amount) ->
                    val name = nodes.firstOrNull { it.id == id }?.name ?: tx("其他", "Other")
                    Text(
                        "  $name  ↑ ${formatBytes(amount.up)} ↓ ${formatBytes(amount.down)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private fun formatRate(bytesPerSec: Long): String = "${formatBytes(bytesPerSec)}/s"

internal fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = arrayOf("KiB", "MiB", "GiB")
    var value = bytes.toDouble()
    var unit = "B"
    for (name in units) {
        value /= 1024.0
        unit = name
        if (value < 1024) break
    }
    return String.format("%.1f %s", value, unit)
}

@OptIn(FlowPreview::class)
@Composable
private fun LogScreen(session: SessionController, locked: Boolean, modifier: Modifier, onBack: () -> Unit) {
    SecretGate(locked) {
        val records by remember(session) {
            session.logHub.revision.sample(150).map { session.logHub.snapshot() }
        }.collectAsStateWithLifecycle(session.logHub.snapshot())
        val context = LocalContext.current
        LogPage(
            records = records,
            onBack = onBack,
            onClear = { session.logHub.clear() },
            onExport = { level, query ->
                val share = {
                    val text = session.logHub.export(level, query)
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                    context.startActivity(Intent.createChooser(send, "导出日志"))
                }
                val activity = context as? FragmentActivity
                if (locked && activity != null) promptUnlock(activity, share) else share()
            },
            modifier = modifier,
        )
    }
}

@Composable
internal fun LogPage(
    records: List<LogRecord>,
    onBack: () -> Unit,
    onClear: () -> Unit,
    onExport: (LogLevel, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var level by remember { mutableStateOf(LogLevel.DEBUG) }
    var query by remember { mutableStateOf("") }
    val shown = records.filter { it.level >= level && (query.isBlank() || it.message.contains(query, ignoreCase = true)) }
    Column(modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        BackButton(onBack)
        Text("日志", style = MaterialTheme.typography.headlineSmall)
        SupportText("只在内存里。导出的也是脱敏之后的文本。")
        SegmentedChoices(
            options = LogLevel.entries.map { it.name to it.name },
            selected = level.name,
            onSelect = { name -> level = LogLevel.entries.first { it.name == name } },
        )
        InputField(query, { query = it }, label = "搜索", singleLine = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TonalButton("清空", Modifier.weight(1f), onClick = onClear)
            PrimaryButton("导出", Modifier.weight(1f)) { onExport(level, query) }
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(shown, key = { it.id }) { record ->
                Text(
                    "${record.level.name} ${record.source} ${record.message}",
                    style = MaterialTheme.typography.bodySmall,
                    color = when (record.level) {
                        LogLevel.ERROR -> MaterialTheme.colorScheme.error
                        LogLevel.WARN -> MaterialTheme.colorScheme.tertiary
                        LogLevel.DEBUG -> MaterialTheme.colorScheme.onSurfaceVariant
                        LogLevel.INFO -> MaterialTheme.colorScheme.onSurface
                    },
                )
            }
        }
    }
}

@Composable
private fun RuleSetScreen(
    state: SessionUiState,
    session: SessionController,
    modifier: Modifier,
    onBack: () -> Unit,
) {
    var url by remember { mutableStateOf("") }
    var outbound by remember { mutableStateOf("proxy") }
    var pin by remember { mutableStateOf("") }
    val choices = ruleOutbounds(state)
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BackButton(onBack)
        Text("规则集", style = MaterialTheme.typography.headlineSmall)
        SupportText("建议不会自动启用。直连只在你添加之后生效，而且流量仍然先进入隧道。")
        state.ruleSets.forEach { item ->
            GroupCard(contentPadding = PaddingValues(16.dp)) {
                Text(item.title, style = MaterialTheme.typography.titleMedium)
                Text("${outboundLabel(item.outbound, state)} · ${item.detail}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                ChoiceFlow(choices, item.outbound) { session.setRuleOutbound(item.id, it) }
                TextButton(onClick = { session.removeRuleSet(item.id) }) { Text("删除") }
            }
        }
        SectionLabel("建议")
        RuleSetPresets.all.forEachIndexed { index, preset ->
            TonalButton("添加${preset.title}（${outboundLabel(preset.outbound, state)}）") { session.addPreset(index) }
        }
        InputField(url, { url = it }, label = "HTTPS .srs 地址", singleLine = true)
        InputField(pin, { pin = it }, label = "SHA-256（可空，添加后会记下实际值）", singleLine = true)
        ChoiceFlow(choices, outbound) { outbound = it }
        PrimaryButton("添加并下载") {
            session.addRuleSet(url, outbound, title = "", tag = "", pin = pin)
            url = ""
            pin = ""
        }
    }
}

@Composable
private fun PanelScreen(
    state: SessionUiState,
    session: SessionController,
    locked: Boolean,
    modifier: Modifier,
    onBack: () -> Unit,
) {
    SecretGate(locked) {
        var base by remember { mutableStateOf("https://") }
        var email by remember { mutableStateOf("") }
        var password by remember { mutableStateOf("") }
        Column(
            modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BackButton(onBack)
            Text("机场面板", style = MaterialTheme.typography.headlineSmall)
            SupportText("目前对接 V2Board 和 Xboard。令牌加密保存，密码只用于这一次登录。")
            if (state.panelEmail != null) {
                GroupCard(contentPadding = PaddingValues(16.dp)) {
                    Text(state.panelEmail, style = MaterialTheme.typography.titleMedium)
                    Text(state.panelPlan ?: "套餐未知", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(state.panelUsage ?: "流量未知", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    state.panelNotices.forEach { notice -> Text(notice) }
                }
                PrimaryButton("导入订阅", onClick = session::importPanelSubscription)
                TonalButton(tx("在浏览器里续费", "Renew in the browser"), onClick = session::openPanelSite)
                DangerButton("退出", onClick = session::logoutPanel)
            } else {
                InputField(base, { base = it }, label = "面板地址", singleLine = true)
                InputField(email, { email = it }, label = "邮箱", singleLine = true)
                InputField(
                    password,
                    { password = it },
                    label = "密码",
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                PrimaryButton("登录") {
                    session.loginPanel(base, email, password)
                    password = ""
                }
            }
        }
    }
}

private fun ruleOutbounds(state: SessionUiState): List<Pair<String, String>> =
    listOf("direct" to "直连", "proxy" to "代理", "block" to "拦截") +
        state.groups.map { ("g-" + it.id.take(14)) to it.name }

private fun outboundLabel(value: String, state: SessionUiState): String = when (value) {
    "direct" -> "直连"
    "block" -> "拦截"
    "proxy" -> "代理"
    else -> state.groups.firstOrNull { "g-" + it.id.take(14) == value }?.name ?: value
}
