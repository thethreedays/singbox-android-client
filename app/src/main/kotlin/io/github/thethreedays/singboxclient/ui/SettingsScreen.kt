package io.github.thethreedays.singboxclient.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.thethreedays.singboxclient.core.CoreLimits
import io.github.thethreedays.singboxclient.core.SingBoxPin
import io.github.thethreedays.singboxclient.session.SessionUiState

@Composable
fun SettingsScreen(
    state: SessionUiState,
    onFakeIp: (Boolean) -> Unit,
    onDnsRace: (Boolean) -> Unit,
    onInterval: (Int) -> Unit,
    onAppLock: (Boolean) -> Unit,
    onSecure: (Boolean) -> Unit,
    onTheme: (String) -> Unit,
    onLanguage: (String) -> Unit,
    onPower: (Boolean) -> Unit,
    onTls: (String, Boolean, Boolean) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val memoryMb = CoreLimits.OOM_LIMIT_BYTES / (1024 * 1024)
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Button(onClick = onBack) { Text("返回") }
        Text("设置", style = MaterialTheme.typography.headlineSmall)
        Text("核心 sing-box ${SingBoxPin.VERSION}。内存软上限 $memoryMb MiB。")
        Text(
            "这些默认是开着的，而且没有开关：全隧道、DNS 劫持、加密 DNS、IPv6 进隧道、" +
                "订阅加密存储、禁止明文日志和禁止备份。速度不能换掉它们。",
            style = MaterialTheme.typography.bodyMedium,
        )
        ToggleRow(
            title = "FakeIP",
            detail = "默认关闭。打开后域名先答成保留地址，少一次真实解析；配错路由时应用会拿着假地址往外连。",
            checked = state.fakeIp,
            onCheckedChange = onFakeIp,
        )
        ToggleRow(
            title = tx("防截屏", "Block screenshots"),
            detail = tx(
                "默认打开。订阅、节点、日志和面板不会出现在最近任务的预览里，也不能截图。",
                "On by default. Subscriptions, nodes, logs and the panel stay out of the recents preview and screenshots.",
            ),
            checked = state.secureScreen,
            onCheckedChange = onSecure,
        )
        ToggleRow(
            title = tx("省电", "Battery saver"),
            detail = tx(
                "系统省电或屏幕关闭时，少做延迟探测，并把后台刷新的间隔拉长。",
                "When the system battery saver is on or the screen is off, probe less often and stretch background refresh.",
            ),
            checked = state.powerSaver,
            onCheckedChange = onPower,
        )
        Text(tx("外观", "Appearance"), style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("system" to tx("跟随系统", "System"), "light" to tx("浅色", "Light"), "dark" to tx("深色", "Dark")).forEach { (value, label) ->
                androidx.compose.material3.FilterChip(selected = state.theme == value, onClick = { onTheme(value) }, label = { Text(label) })
            }
        }
        Text(tx("语言", "Language"), style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("system" to tx("跟随系统", "System"), "zh" to "简体中文", "en" to "English").forEach { (value, label) ->
                androidx.compose.material3.FilterChip(selected = state.language == value, onClick = { onLanguage(value) }, label = { Text(label) })
            }
        }
        Text(tx("TLS", "TLS"), style = MaterialTheme.typography.titleMedium)
        Text(tx(
            "指纹默认 chrome。ECH 默认关闭，因为打开后会用加密 DNS 查询目标域名的 HTTPS 记录。后量子密钥交换默认打开。",
            "Fingerprint defaults to chrome. ECH is off because it asks encrypted DNS for the destination's HTTPS record. Post-quantum key exchange is on.",
        ), style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("chrome", "firefox", "safari", "ios", "android", "off").forEach { value ->
                androidx.compose.material3.FilterChip(
                    selected = state.utlsFingerprint == value,
                    onClick = { onTls(value, state.ech, state.postQuantum) },
                    label = { Text(value) },
                )
            }
        }
        ToggleRow(
            title = "ECH",
            detail = tx("加密 ClientHello。会向 DoH 查询目标域名。", "Encrypts the ClientHello. Queries DoH for the destination name."),
            checked = state.ech,
            onCheckedChange = { onTls(state.utlsFingerprint, it, state.postQuantum) },
        )
        ToggleRow(
            title = "X25519MLKEM768",
            detail = tx("后量子密钥交换。这是 sing-box 1.13 起的默认曲线之一。", "Post-quantum key exchange. It is one of sing-box's default curves since 1.13."),
            checked = state.postQuantum,
            onCheckedChange = { onTls(state.utlsFingerprint, state.ech, it) },
        )
        ToggleRow(
            title = "应用锁",
            detail = "打开后，进入应用以及查看订阅、日志、面板都要生物识别或设备密码。隧道和后台刷新不因此停掉。",
            checked = state.appLock,
            onCheckedChange = onAppLock,
        )
        Text("订阅自动更新", style = MaterialTheme.typography.titleMedium)
        Text(
            "默认关闭。打开后按所选间隔在有网络且电量不低时刷新。失败会留下旧节点。",
            style = MaterialTheme.typography.bodySmall,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0 to "关闭", 6 to "6 小时", 12 to "12 小时", 24 to "24 小时").forEach { (hours, label) ->
                androidx.compose.material3.FilterChip(
                    selected = state.subscriptionUpdateHours == hours,
                    onClick = { onInterval(hours) },
                    label = { Text(label) },
                )
            }
        }
        ToggleRow(
            title = "DNS 竞速",
            detail = "两条 DoH 同时问，谁先给出可用答案用谁。两条都加密，所以默认开启。",
            checked = state.dnsRace,
            onCheckedChange = onDnsRace,
        )
        Button(
            onClick = {
                context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("打开系统 VPN 设置")
        }
        Text(
            "请在系统里打开“始终开启的 VPN”，并打开“封锁没有 VPN 的连接”。" +
                "应用能做的是不留旁路；真正的断网保护要系统锁定模式一起才完整。",
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
internal fun ToggleRow(
    title: String,
    detail: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
