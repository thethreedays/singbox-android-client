package io.github.thethreedays.singboxclient.ui

import android.content.Intent
import androidx.fragment.app.FragmentActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.activity.compose.BackHandler
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.thethreedays.singboxclient.core.LiveConnection
import io.github.thethreedays.singboxclient.core.LogLevel
import io.github.thethreedays.singboxclient.core.LogRecord
import io.github.thethreedays.singboxclient.core.TrafficChart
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
    BackHandler(enabled = page != "menu") { page = OverlayBack.closeMore(page) }
    when (page) {
        "logs" -> LogScreen(session, state.appLock, Modifier.fillMaxSize().then(modifier)) { page = "menu" }
        "rules" -> RuleSetScreen(state, session, modifier) { page = "menu" }
        "panel" -> PanelScreen(state, session, state.appLock, modifier) { page = "menu" }
        "leak" -> LeakScreen(session, state, modifier) { page = "menu" }
        "chain" -> ChainScreen(state, session, modifier) { page = "menu" }
        "groups" -> GroupScreen(state, session, modifier) { page = "menu" }
        "profiles" -> ProfileScreen(state, session, modifier) { page = "menu" }
        "backup" -> BackupScreen(session, modifier) { page = "menu" }
        "security" -> SecurityScreen(session, state, modifier) { page = "menu" }
        "diagnostics" -> DiagnosticsScreen(state, session, onBack = { page = "menu" }, modifier = modifier)
        "daily" -> DailyScreen(session, state, modifier) { page = "menu" }
        else -> {
            MoreMenu(
                groups = listOf(
                    tx("记录", "Records") to listOf(
                        tx("日志", "Logs") to { page = "logs" },
                    ),
                    tx("安全与连接诊断", "Security & diagnostics") to listOf(
                        tx("安全", "Security") to { page = "security" },
                        tx("连接诊断", "Connection diagnostics") to { page = "diagnostics" },
                        tx("泄漏自检", "Leak check") to { page = "leak" },
                    ),
                    tx("规则与代理", "Rules & proxies") to listOf(
                        tx("规则集", "Rule sets") to { page = "rules" },
                        tx("链式代理", "Chain") to { page = "chain" },
                        tx("策略组", "Groups") to { page = "groups" },
                        tx("多配置", "Profiles") to { page = "profiles" },
                    ),
                    tx("工具", "Tools") to listOf(
                        tx("机场面板", "Panel") to { page = "panel" },
                        tx("日常", "Daily") to { page = "daily" },
                        tx("加密备份", "Encrypted backup") to { page = "backup" },
                    ),
                ),
                settings = tx("设置", "Settings") to onOpenSettings,
                modifier = modifier,
            )
        }
    }
}

@Composable
internal fun MoreMenu(
    groups: List<Pair<String, List<Pair<String, () -> Unit>>>>,
    settings: Pair<String, () -> Unit>,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(tx("更多", "More"), style = MaterialTheme.typography.headlineSmall)
        groups.forEach { (title, entries) ->
            SectionLabel(title)
            MenuGroup(entries)
        }
        SectionLabel(tx("应用", "App"))
        MenuGroup(listOf(settings))
    }
}

@Composable
fun TrafficScreen(session: SessionController, state: SessionUiState, modifier: Modifier = Modifier) {
    // 流量一秒钟变一次。单独收集，不放进整个界面状态，否则首页和节点列表也会跟着重组。
    val traffic by session.traffic.collectAsStateWithLifecycle()
    val connections by session.liveConnections.collectAsStateWithLifecycle()
    val days by session.trafficDays.collectAsStateWithLifecycle()
    var speeds by remember { mutableStateOf(emptyList<TrafficChart.SpeedPoint>()) }
    LaunchedEffect(traffic.upBytesPerSec, traffic.downBytesPerSec) {
        // 只留最近一段速率，画波形，不把历史写进磁盘。
        speeds = TrafficChart.push(speeds, traffic.upBytesPerSec, traffic.downBytesPerSec)
    }
    ProtectWindow(secret = true)
    TrafficPage(
        traffic = traffic,
        connections = connections,
        trafficAvailable = state.trafficAvailable,
        onClose = session::closeLiveConnection,
        onAddRule = session::addConnectionRule,
        speeds = speeds,
        days = days,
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
    onAddRule: (String, String) -> Unit = { _, _ -> },
    speeds: List<TrafficChart.SpeedPoint> = emptyList(),
    days: List<Pair<Long, Map<String, TrafficLedger.Counter>>> = emptyList(),
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(tx("流量", "Traffic"), style = MaterialTheme.typography.headlineSmall)
        }
        item { SpeedCard(traffic) }
        item { SpeedSparkline(speeds) }
        item { WeekBars(days) }
        if (!trafficAvailable) {
            item { SupportText(phrase("没有链接 libbox 时这里没有实时数据。不会去建一个空隧道凑数。")) }
        }
        items(connections, key = { it.id }) { connection ->
            ConnectionRow(connection, onAddRule) { onClose(connection.id) }
        }
        item { history() }
    }
}

@Composable
private fun SpeedCard(sample: TrafficSample) {
    GroupCard(contentPadding = PaddingValues(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SpeedFigure("↑  " + tx("上行", "Up"), formatRate(sample.upBytesPerSec), Modifier.weight(1f))
            SpeedFigure("↓  " + tx("下行", "Down"), formatRate(sample.downBytesPerSec), Modifier.weight(1f))
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp, start = 4.dp, end = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(tx("累计", "Total"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                "↑ ${formatBytes(sample.upTotal)}     ↓ ${formatBytes(sample.downTotal)}",
                style = HangxianMonoMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SpeedFigure(label: String, value: String, modifier: Modifier) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                value,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontFeatureSettings = "tnum",
                ),
            )
        }
    }
}

@Composable
private fun ConnectionRow(
    connection: LiveConnection,
    onAddRule: (String, String) -> Unit,
    onClose: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tx("当前连接", "Current connection"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        GroupCard {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("${connection.network} · ${connection.outbound}", style = MaterialTheme.typography.titleSmall)
                        Text(connection.destination, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (connection.rule.isNotBlank()) {
                            Text(
                                tx("规则 ${connection.rule}", "Rule ${connection.rule}"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    TextButton(onClick = onClose) { Text(tx("关闭", "Close")) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { onAddRule(connection.destination, "direct") }) { Text(phrase("直连")) }
                    TextButton(onClick = { onAddRule(connection.destination, "proxy") }) { Text(phrase("代理")) }
                    TextButton(onClick = { onAddRule(connection.destination, "block") }) { Text(phrase("拦截")) }
                }
            }
        }
    }
}

@Composable
private fun SpeedSparkline(points: List<TrafficChart.SpeedPoint>) {
    val upColor = MaterialTheme.colorScheme.primary
    val downColor = MaterialTheme.colorScheme.tertiary
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val peak = if (points.isEmpty()) 0L else TrafficChart.peak(points)
    GroupCard(contentPadding = PaddingValues(16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(phrase("实时速率"), style = MaterialTheme.typography.titleSmall)
            Text(
                tx("峰值 ${formatRate(peak)}", "Peak ${formatRate(peak)}"),
                style = HangxianMono,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Canvas(Modifier.fillMaxWidth().height(84.dp).padding(top = 8.dp)) {
            drawLine(gridColor, Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = 1.dp.toPx())
            drawLine(gridColor, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), strokeWidth = 1.dp.toPx())
            drawLine(gridColor, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
            if (points.size < 2) return@Canvas
            val max = TrafficChart.peak(points).toFloat().coerceAtLeast(1f)
            val step = size.width / (points.size - 1).coerceAtLeast(1)
            fun pathOf(value: (TrafficChart.SpeedPoint) -> Long): Path {
                val path = Path()
                points.forEachIndexed { index, point ->
                    val x = index * step
                    val y = size.height - (value(point).toFloat() / max) * size.height
                    if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                return path
            }
            drawPath(pathOf { it.up }, upColor, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
            drawPath(pathOf { it.down }, downColor, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
        }
        Row(modifier = Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("— " + phrase("上行"), style = MaterialTheme.typography.labelSmall, color = upColor)
            Text("— " + phrase("下行"), style = MaterialTheme.typography.labelSmall, color = downColor)
        }
    }
}

@Composable
private fun WeekBars(days: List<Pair<Long, Map<String, TrafficLedger.Counter>>>) {
    val today = System.currentTimeMillis() / 86_400_000L
    val bars = TrafficChart.week(days, today)
    val peak = bars.maxOfOrNull { it.total }?.coerceAtLeast(1L) ?: 1L
    val upColor = MaterialTheme.colorScheme.primary
    val downColor = MaterialTheme.colorScheme.tertiary
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    GroupCard(contentPadding = PaddingValues(16.dp)) {
        Text(phrase("近 7 天"), style = MaterialTheme.typography.titleSmall)
        Canvas(Modifier.fillMaxWidth().height(92.dp).padding(top = 8.dp)) {
            drawLine(gridColor, Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = 1.dp.toPx())
            drawLine(gridColor, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
            val slot = size.width / bars.size
            val corner = CornerRadius(4.dp.toPx(), 4.dp.toPx())
            bars.forEachIndexed { index, bar ->
                val width = slot * 0.28f
                val upH = (size.height * TrafficChart.barFraction(bar.up, peak)).coerceAtLeast(0f)
                val downH = (size.height * TrafficChart.barFraction(bar.down, peak)).coerceAtLeast(0f)
                val left = index * slot + slot * 0.18f
                if (upH > 0f) {
                    drawRoundRect(
                        upColor,
                        topLeft = Offset(left, size.height - upH),
                        size = androidx.compose.ui.geometry.Size(width, upH),
                        cornerRadius = corner,
                    )
                }
                if (downH > 0f) {
                    drawRoundRect(
                        downColor,
                        topLeft = Offset(left + width + 2.dp.toPx(), size.height - downH),
                        size = androidx.compose.ui.geometry.Size(width, downH),
                        cornerRadius = corner,
                    )
                }
            }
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
    val formatter = remember {
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tx("最近几天", "Recent days"), style = MaterialTheme.typography.titleMedium)
        GroupCard(contentPadding = PaddingValues(16.dp)) {
            days.forEachIndexed { index, (day, amounts) ->
                if (index > 0) HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                val dateLabel = formatter.format(java.util.Date(day * 86_400_000L))
                val up = amounts.values.sumOf { it.up }
                val down = amounts.values.sumOf { it.down }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(dateLabel, style = HangxianMonoMedium, color = MaterialTheme.colorScheme.onSurface)
                    Text("↑ ${formatBytes(up)}  ↓ ${formatBytes(down)}", style = HangxianMono, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                amounts.entries.take(3).forEach { (id, amount) ->
                    val name = nodes.firstOrNull { it.id == id }?.name ?: tx("其他", "Other")
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 8.dp, top = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            "↑ ${formatBytes(amount.up)}  ↓ ${formatBytes(amount.down)}",
                            style = HangxianMono,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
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
        Text(tx("日志", "Logs"), style = MaterialTheme.typography.headlineSmall)
        SupportText(tx("只在内存里。导出的也是脱敏之后的文本。", "Kept in memory only. Export is redacted too."))
        SegmentedChoices(
            options = LogLevel.entries.map { it.name to it.name },
            selected = level.name,
            onSelect = { name -> level = LogLevel.entries.first { it.name == name } },
        )
        InputField(query, { query = it }, label = tx("搜索", "Search"), singleLine = true, leadingIcon = HangxianIcons.Search)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuietButton(tx("清空", "Clear"), Modifier.weight(1f), onClick = onClear)
            PrimaryButton(tx("导出", "Export"), Modifier.weight(1f)) { onExport(level, query) }
        }
        GroupCard {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                items(shown, key = { it.id }) { record ->
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        LevelBadge(record.level.name)
                        Column(Modifier.padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(record.source, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(record.message, style = HangxianMono, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
}

@Composable
internal fun RuleSetScreen(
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
        Text(phrase("规则集"), style = MaterialTheme.typography.headlineSmall)
        SupportText(phrase("建议不会自动启用。直连只在你添加之后生效，而且流量仍然先进入隧道。"))
        state.ruleSets.forEach { item ->
            GroupCard(contentPadding = PaddingValues(16.dp)) {
                Text(phrase(item.title), style = MaterialTheme.typography.titleMedium)
                Text("${outboundLabel(item.outbound, state)} · ${phrase(item.detail)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                ChoiceFlow(choices, item.outbound) { session.setRuleOutbound(item.id, it) }
                TextButton(onClick = { session.removeRuleSet(item.id) }) { Text(phrase("删除")) }
            }
        }
        SectionLabel(phrase("建议"))
        RuleSetPresets.all.forEachIndexed { index, preset ->
            val outboundZh = when (preset.outbound) {
                "direct" -> "直连"
                "block" -> "拦截"
                else -> "代理"
            }
            TonalButton(phrase("添加${preset.title}（$outboundZh）")) { session.addPreset(index) }
        }
        InputField(url, { url = it }, label = phrase("HTTPS .srs 地址"), singleLine = true)
        InputField(pin, { pin = it }, label = phrase("SHA-256（可空，添加后会记下实际值）"), singleLine = true)
        ChoiceFlow(choices, outbound) { outbound = it }
        PrimaryButton(phrase("添加并下载")) {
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
            Text(phrase("机场面板"), style = MaterialTheme.typography.headlineSmall)
            SupportText(phrase("目前对接 V2Board 和 Xboard。令牌加密保存，密码只用于这一次登录。"))
            if (state.panelEmail != null) {
                GroupCard(contentPadding = PaddingValues(16.dp)) {
                    Text(state.panelEmail, style = MaterialTheme.typography.titleMedium)
                    Text(state.panelPlan ?: phrase("套餐未知"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(state.panelUsage ?: phrase("流量未知"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    state.panelNotices.forEach { notice -> Text(notice) }
                }
                PrimaryButton(phrase("导入订阅"), onClick = session::importPanelSubscription)
                TonalButton(tx("在浏览器里续费", "Renew in the browser"), onClick = session::openPanelSite)
                DangerButton(phrase("退出"), onClick = session::logoutPanel)
            } else {
                InputField(base, { base = it }, label = phrase("面板地址"), singleLine = true)
                InputField(email, { email = it }, label = phrase("邮箱"), singleLine = true)
                InputField(
                    password,
                    { password = it },
                    label = phrase("密码"),
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                PrimaryButton(phrase("登录")) {
                    session.loginPanel(base, email, password)
                    password = ""
                }
            }
        }
    }
}

@Composable
private fun ruleOutbounds(state: SessionUiState): List<Pair<String, String>> =
    listOf("direct" to phrase("直连"), "proxy" to phrase("代理"), "block" to phrase("拦截")) +
        state.groups.map { ("g-" + it.id.take(14)) to it.name }

@Composable
private fun outboundLabel(value: String, state: SessionUiState): String = when (value) {
    "direct" -> phrase("直连")
    "block" -> phrase("拦截")
    "proxy" -> phrase("代理")
    else -> state.groups.firstOrNull { "g-" + it.id.take(14) == value }?.name ?: value
}
