package io.github.thethreedays.singboxclient.ui

import android.content.Intent
import androidx.fragment.app.FragmentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.thethreedays.singboxclient.core.LiveConnection
import io.github.thethreedays.singboxclient.core.LogLevel
import io.github.thethreedays.singboxclient.core.TrafficSample
import io.github.thethreedays.singboxclient.session.SessionController
import io.github.thethreedays.singboxclient.session.SessionUiState
import io.github.thethreedays.singboxclient.subscription.RuleSetPresets
import io.github.thethreedays.singboxclient.ui.tx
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
        else -> Column(
            modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("更多", style = MaterialTheme.typography.headlineSmall)
            Button(onClick = { page = "logs" }, modifier = Modifier.fillMaxWidth()) { Text(tx("日志", "Logs")) }
            Button(onClick = { page = "rules" }, modifier = Modifier.fillMaxWidth()) { Text(tx("规则集", "Rule sets")) }
            Button(onClick = { page = "panel" }, modifier = Modifier.fillMaxWidth()) { Text(tx("机场面板", "Panel")) }
            Button(onClick = { page = "security" }, modifier = Modifier.fillMaxWidth()) { Text(tx("安全", "Security")) }
            Button(onClick = { page = "speed" }, modifier = Modifier.fillMaxWidth()) { Text(tx("性能", "Performance")) }
            Button(onClick = { page = "daily" }, modifier = Modifier.fillMaxWidth()) { Text(tx("日常", "Daily")) }
            Button(onClick = { page = "leak" }, modifier = Modifier.fillMaxWidth()) { Text(tx("泄漏自检", "Leak check")) }
            Button(onClick = { page = "chain" }, modifier = Modifier.fillMaxWidth()) { Text(tx("链式代理", "Chain")) }
            Button(onClick = { page = "groups" }, modifier = Modifier.fillMaxWidth()) { Text(tx("策略组", "Groups")) }
            Button(onClick = { page = "profiles" }, modifier = Modifier.fillMaxWidth()) { Text(tx("多配置", "Profiles")) }
            Button(onClick = { editing = null; page = "editor" }, modifier = Modifier.fillMaxWidth()) { Text(tx("手动添加节点", "Add node")) }
            Button(onClick = { page = "scan" }, modifier = Modifier.fillMaxWidth()) { Text(tx("扫描二维码", "Scan QR")) }
            Button(onClick = { page = "backup" }, modifier = Modifier.fillMaxWidth()) { Text(tx("加密备份", "Encrypted backup")) }
            Button(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) { Text(tx("设置", "Settings")) }
            state.nodes.take(8).forEach { node ->
                Button(onClick = { shareId = node.id; page = "share" }, modifier = Modifier.fillMaxWidth()) {
                    Text(tx("分享 ${node.name}", "Share ${node.name}"))
                }
            }
        }
    }
}

@Composable
fun TrafficScreen(session: SessionController, trafficAvailable: Boolean, modifier: Modifier = Modifier) {
    // 流量一秒钟变一次。单独收集，不放进整个界面状态，否则首页和节点列表也会跟着重组。
    val traffic by session.traffic.collectAsStateWithLifecycle()
    val connections by session.liveConnections.collectAsStateWithLifecycle()
    ProtectWindow(secret = true)
    Column(modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("流量", style = MaterialTheme.typography.headlineSmall)
        Text(speedLine(traffic))
        if (!trafficAvailable) {
            Text("没有链接 libbox 时这里没有实时数据。不会去建一个空隧道凑数。")
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(connections, key = { it.id }) { connection ->
                ConnectionRow(connection) { session.closeLiveConnection(connection.id) }
            }
        }
    }
}

@Composable
private fun ConnectionRow(connection: LiveConnection, onClose: () -> Unit) {
    Column {
        Text("${connection.network} · ${connection.outbound}", style = MaterialTheme.typography.titleSmall)
        Text(connection.destination, style = MaterialTheme.typography.bodySmall)
        Button(onClick = onClose) { Text("关闭") }
    }
}

private fun speedLine(sample: TrafficSample): String {
    return "↑ ${formatRate(sample.upBytesPerSec)}  ↓ ${formatRate(sample.downBytesPerSec)}\n" +
        "累计 ↑ ${formatBytes(sample.upTotal)}  ↓ ${formatBytes(sample.downTotal)}"
}

@OptIn(FlowPreview::class)
@Composable
private fun LogScreen(session: SessionController, locked: Boolean, modifier: Modifier, onBack: () -> Unit) {
    SecretGate(locked) {
        var level by remember { mutableStateOf(LogLevel.DEBUG) }
        var query by remember { mutableStateOf("") }
        val records by remember(session) {
            session.logHub.revision.sample(150).map { session.logHub.snapshot() }
        }.collectAsStateWithLifecycle(session.logHub.snapshot())
        val shown = records.filter { it.level >= level && (query.isBlank() || it.message.contains(query, ignoreCase = true)) }
        val context = LocalContext.current
        Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("日志", style = MaterialTheme.typography.headlineSmall)
            Text("只在内存里。导出的也是脱敏之后的文本。")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LogLevel.entries.forEach { item ->
                    FilterChip(selected = level == item, onClick = { level = item }, label = { Text(item.name) })
                }
            }
            OutlinedTextField(query, { query = it }, label = { Text("搜索") }, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onBack) { Text("返回") }
                Button(onClick = { session.logHub.clear() }) { Text("清空") }
                Button(onClick = {
                    val share = {
                        val text = session.logHub.export(level, query)
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                        context.startActivity(Intent.createChooser(send, "导出日志"))
                    }
                    val activity = context as? FragmentActivity
                    if (locked && activity != null) promptUnlock(activity, share) else share()
                }) { Text("导出") }
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(shown, key = { it.id }) { record ->
                    Text("${record.level.name} ${record.source} ${record.message}", style = MaterialTheme.typography.bodySmall)
                }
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
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("规则集", style = MaterialTheme.typography.headlineSmall)
        Text("建议不会自动启用。直连只在你添加之后生效，而且流量仍然先进入隧道。")
        Button(onClick = onBack) { Text("返回") }
        state.ruleSets.forEach { item ->
            Text(item.title, style = MaterialTheme.typography.titleMedium)
            Text("${outboundLabel(item.outbound, state)} · ${item.detail}")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ruleOutbounds(state).forEach { (value, label) ->
                    FilterChip(
                        selected = item.outbound == value,
                        onClick = { session.setRuleOutbound(item.id, value) },
                        label = { Text(label) },
                    )
                }
            }
            Button(onClick = { session.removeRuleSet(item.id) }) { Text("删除") }
        }
        Text("建议", style = MaterialTheme.typography.titleMedium)
        RuleSetPresets.all.forEachIndexed { index, preset ->
            Button(onClick = { session.addPreset(index) }, modifier = Modifier.fillMaxWidth()) {
                Text("添加${preset.title}（${outboundLabel(preset.outbound, state)}）")
            }
        }
        OutlinedTextField(url, { url = it }, label = { Text("HTTPS .srs 地址") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(pin, { pin = it }, label = { Text("SHA-256（可空，添加后会记下实际值）") }, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ruleOutbounds(state).forEach { (value, label) ->
                FilterChip(selected = outbound == value, onClick = { outbound = value }, label = { Text(label) })
            }
        }
        Button(onClick = {
            session.addRuleSet(url, outbound, title = "", tag = "", pin = pin)
            url = ""
            pin = ""
        }, modifier = Modifier.fillMaxWidth()) { Text("添加并下载") }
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
            modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("机场面板", style = MaterialTheme.typography.headlineSmall)
            Text("目前对接 V2Board 和 Xboard。令牌加密保存，密码只用于这一次登录。")
            Button(onClick = onBack) { Text("返回") }
            if (state.panelEmail != null) {
                Text(state.panelEmail)
                Text(state.panelPlan ?: "套餐未知")
                Text(state.panelUsage ?: "流量未知")
                Button(onClick = session::importPanelSubscription, modifier = Modifier.fillMaxWidth()) { Text("导入订阅") }
                Button(onClick = session::openPanelSite, modifier = Modifier.fillMaxWidth()) { Text(tx("在浏览器里续费", "Renew in the browser")) }
                state.panelNotices.forEach { notice -> Text(notice) }
                Button(onClick = session::logoutPanel, modifier = Modifier.fillMaxWidth()) { Text("退出") }
            } else {
                OutlinedTextField(base, { base = it }, label = { Text("面板地址") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(email, { email = it }, label = { Text("邮箱") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    password,
                    { password = it },
                    label = { Text("密码") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = {
                        session.loginPanel(base, email, password)
                        password = ""
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("登录") }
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

private fun formatRate(bytesPerSec: Long): String = "${formatBytes(bytesPerSec)}/s"

private fun formatBytes(bytes: Long): String {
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
