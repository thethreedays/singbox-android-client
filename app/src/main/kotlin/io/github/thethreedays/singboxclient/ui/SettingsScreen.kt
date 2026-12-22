package io.github.thethreedays.singboxclient.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BackButton(onBack)
        Text(tx("设置", "Settings"), style = MaterialTheme.typography.headlineSmall)
        SupportText(tx("核心 sing-box ${SingBoxPin.VERSION}。内存软上限 $memoryMb MiB。", "Core sing-box ${SingBoxPin.VERSION}. Soft memory cap $memoryMb MiB."))
        Notice(
            tx(
                "这些默认是开着的，而且没有开关：全隧道、DNS 劫持、加密 DNS、IPv6 进隧道、订阅加密存储、禁止明文日志和禁止备份。速度不能换掉它们。",
                "These stay on, with no switch: full tunnel, DNS hijack, encrypted DNS, IPv6 in the tunnel, encrypted subscription storage, no plaintext logs, and no backup. Speed does not replace them.",
            ),
        )
        ToggleCard(
            listOf(
                ToggleSpec(
                    title = "FakeIP",
                    detail = tx(
                        "默认关闭。打开后域名先答成保留地址，少一次真实解析；配错路由时应用会拿着假地址往外连。",
                        "Off by default. Names first resolve to a reserved address. If routing is wrong, apps will try to send that fake address out.",
                    ),
                    checked = state.fakeIp,
                    onCheckedChange = onFakeIp,
                ),
                ToggleSpec(
                    title = tx("防截屏", "Block screenshots"),
                    detail = tx(
                        "默认打开。订阅、节点、日志和面板不会出现在最近任务的预览里，也不能截图。",
                        "On by default. Subscriptions, nodes, logs and the panel stay out of the recents preview and screenshots.",
                    ),
                    checked = state.secureScreen,
                    onCheckedChange = onSecure,
                ),
                ToggleSpec(
                    title = tx("省电", "Battery saver"),
                    detail = tx(
                        "系统省电或屏幕关闭时，少做延迟探测，并把后台刷新的间隔拉长。",
                        "When the system battery saver is on or the screen is off, probe less often and stretch background refresh.",
                    ),
                    checked = state.powerSaver,
                    onCheckedChange = onPower,
                ),
            ),
        )
        SectionLabel(tx("外观", "Appearance"))
        SegmentedChoices(
            options = listOf("system" to tx("跟随系统", "System"), "light" to tx("浅色", "Light"), "dark" to tx("深色", "Dark")),
            selected = state.theme,
            onSelect = onTheme,
        )
        SectionLabel(tx("语言", "Language"))
        SegmentedChoices(
            options = listOf("system" to tx("跟随系统", "System"), "zh" to "简体中文", "en" to "English"),
            selected = state.language,
            onSelect = onLanguage,
        )
        SectionLabel(tx("TLS", "TLS"))
        SupportText(
            tx(
                "指纹默认 chrome。ECH 默认关闭，因为打开后会用加密 DNS 查询目标域名的 HTTPS 记录。后量子密钥交换默认打开。",
                "Fingerprint defaults to chrome. ECH is off because it asks encrypted DNS for the destination's HTTPS record. Post-quantum key exchange is on.",
            ),
        )
        ChoiceFlow(
            options = listOf("chrome", "firefox", "safari", "ios", "android", "off").map { it to it },
            selected = state.utlsFingerprint,
            onSelect = { onTls(it, state.ech, state.postQuantum) },
        )
        ToggleCard(
            listOf(
                ToggleSpec(
                    title = "ECH",
                    detail = tx("加密 ClientHello。会向 DoH 查询目标域名。", "Encrypts the ClientHello. Queries DoH for the destination name."),
                    checked = state.ech,
                    onCheckedChange = { onTls(state.utlsFingerprint, it, state.postQuantum) },
                ),
                ToggleSpec(
                    title = "X25519MLKEM768",
                    detail = tx("后量子密钥交换。这是 sing-box 1.13 起的默认曲线之一。", "Post-quantum key exchange. It is one of sing-box's default curves since 1.13."),
                    checked = state.postQuantum,
                    onCheckedChange = { onTls(state.utlsFingerprint, state.ech, it) },
                ),
                ToggleSpec(
                    title = tx("应用锁", "App lock"),
                    detail = tx(
                        "打开后，进入应用以及查看订阅、日志、面板都要生物识别或设备密码。隧道和后台刷新不因此停掉。",
                        "Opening the app and viewing subscriptions, logs, or the panel then needs biometrics or the device PIN. The tunnel and background refresh keep running.",
                    ),
                    checked = state.appLock,
                    onCheckedChange = onAppLock,
                ),
            ),
        )
        SectionLabel(tx("订阅自动更新", "Subscription refresh"))
        SupportText(tx("默认关闭。打开后按所选间隔在有网络且电量不低时刷新。失败会留下旧节点。", "Off by default. When on, refresh on the chosen interval if the network is up and the battery is not low. A failure keeps the old nodes."))
        SegmentedChoices(
            options = listOf(0 to tx("关闭", "Off"), 6 to tx("6 小时", "6 h"), 12 to tx("12 小时", "12 h"), 24 to tx("24 小时", "24 h")).map { (hours, label) -> hours.toString() to label },
            selected = state.subscriptionUpdateHours.toString(),
            onSelect = { onInterval(it.toInt()) },
        )
        ToggleCard(
            listOf(
                ToggleSpec(
                    title = tx("DNS 竞速", "DNS race"),
                    detail = tx("两条 DoH 同时问，谁先给出可用答案用谁。两条都加密，所以默认开启。", "Two DoH resolvers are asked together. Both are encrypted, so this is on by default."),
                    checked = state.dnsRace,
                    onCheckedChange = onDnsRace,
                ),
            ),
        )
        PrimaryButton(
            text = tx("打开系统 VPN 设置", "Open system VPN settings"),
            onClick = {
                context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            },
        )
        SupportText(
            tx(
                "请在系统里打开“始终开启的 VPN”，并打开“封锁没有 VPN 的连接”。应用能做的是不留旁路；真正的断网保护要系统锁定模式一起才完整。",
                "Turn on Always-on VPN and Block connections without VPN in system settings. The app leaves no bypass. Full leak protection still needs the system lockdown.",
            ),
        )
    }
}
