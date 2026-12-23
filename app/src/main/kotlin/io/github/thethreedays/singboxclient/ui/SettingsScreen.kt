package io.github.thethreedays.singboxclient.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.github.thethreedays.singboxclient.core.CoreLimits
import io.github.thethreedays.singboxclient.core.SingBoxPin
import io.github.thethreedays.singboxclient.session.SessionUiState
import io.github.thethreedays.singboxclient.subscription.DnsUpstream
import io.github.thethreedays.singboxclient.subscription.FetchPolicy
import io.github.thethreedays.singboxclient.subscription.LatencyEndpoint

@Composable
fun SettingsScreen(
    state: SessionUiState,
    onInterval: (Int) -> Unit,
    onAppLock: (Boolean) -> Unit,
    onSecure: (Boolean) -> Unit,
    onTheme: (String) -> Unit,
    onLanguage: (String) -> Unit,
    onPower: (Boolean) -> Unit,
    onNotifications: (Boolean) -> Unit,
    onRequestNotifications: () -> Unit,
    onAddTile: () -> Unit,
    tileHint: Boolean,
    onTunEnabled: (Boolean) -> Unit = {},
    onOpenAdvanced: () -> Unit,
    onOpenDiagnostics: () -> Unit = {},
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val memoryMb = CoreLimits.OOM_LIMIT_BYTES / (1024 * 1024)
    val notificationsGranted = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    LaunchedEffect(Unit) { /* 权限状态在重组时重读，从系统对话框回来后开关旁的说明会更新。 */ }
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BackButton(onBack)
        Text(tx("设置", "Settings"), style = MaterialTheme.typography.headlineSmall)
        SupportText(tx("核心 sing-box ${SingBoxPin.VERSION}。内存软上限 $memoryMb MiB。", "Core sing-box ${SingBoxPin.VERSION}. Soft memory cap $memoryMb MiB."))
        Notice(
            tx(
                "这些默认是开着的：TUN 全隧道、DNS 劫持、加密 DNS、IPv6 进隧道、订阅加密存储、禁止明文日志和禁止备份。速度不能换掉它们。关掉 TUN 后只剩本地代理。",
                "These stay on by default: TUN full tunnel, DNS hijack, encrypted DNS, IPv6 in the tunnel, encrypted subscription storage, no plaintext logs, and no backup. Speed does not replace them. Turning TUN off leaves only the local proxy.",
            ),
        )

        SectionLabel(tx("连接与安全", "Connection & security"))
        ToggleCard(
            listOf(
                ToggleSpec(
                    title = tx("TUN 全隧道模式", "TUN full-tunnel mode"),
                    detail = tx(
                        "开启时通过虚拟网卡接管全机流量和 DNS，防泄漏最强；关闭时仅启动本地 HTTP/SOCKS 混合代理端口，不接管全局路由",
                        "When on, a virtual interface takes all device traffic and DNS, which is the strongest leak protection. When off, only a local HTTP/SOCKS mixed port starts, and system routing is left alone.",
                    ),
                    checked = state.tunEnabled,
                    onCheckedChange = onTunEnabled,
                ),
            ),
        )
        SupportText(
            if (state.alwaysOn && state.blockWithoutVpn) {
                tx("始终开启和未连接阻断都已指向航道。", "Always-on and block-without-VPN both point at this app.")
            } else {
                tx("始终开启或未连接阻断还没在系统里打开。", "Always-on or block-without-VPN is not on in system settings.")
            },
        )
        PrimaryButton(tx("打开系统 VPN 设置", "Open system VPN settings")) {
            context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        SupportText(
            tx(
                "请在系统里打开“始终开启的 VPN”，并打开“封锁没有 VPN 的连接”。应用能做的是不留旁路；真正的断网保护要系统锁定模式一起才完整。",
                "Turn on Always-on VPN and Block connections without VPN in system settings. The app leaves no bypass. Full leak protection still needs the system lockdown.",
            ),
        )
        TonalButton(tx("添加快速设置磁贴", "Add Quick Settings tile"), onClick = onAddTile)
        if (tileHint) {
            SupportText(tx("下拉通知栏，打开编辑，把「航道」磁贴拖进去。", "Pull down the shade, open edit, and drag the Hangdao tile in."))
        }
        ToggleCard(
            listOf(
                ToggleSpec(
                    title = tx("通知", "Notifications"),
                    detail = tx(
                        "关闭后不再发起到期提醒。VPN 连着时，系统仍要求保留一条前台通知。",
                        "When off, expiry reminders stop. Android still requires a foreground notification while the VPN is active.",
                    ),
                    checked = state.notificationsEnabled,
                    onCheckedChange = onNotifications,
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
        if (state.notificationsEnabled && !notificationsGranted) {
            TonalButton(tx("授予通知权限", "Grant notification permission"), onClick = onRequestNotifications)
        }

        SectionLabel(tx("通用", "General"))
        SectionLabel(tx("语言", "Language"))
        ChoiceFlow(
            options = listOf(
                "system" to tx("跟随系统", "System"),
                "zh" to "简体中文",
                "zh-TW" to "繁體中文",
                "en" to "English",
                "ja" to "日本語",
            ),
            selected = state.language,
            onSelect = onLanguage,
        )
        SectionLabel(tx("外观", "Appearance"))
        SegmentedChoices(
            options = listOf("system" to tx("跟随系统", "System"), "light" to tx("浅色", "Light"), "dark" to tx("深色", "Dark")),
            selected = state.theme,
            onSelect = onTheme,
        )
        ToggleCard(
            listOf(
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
        SectionLabel(tx("订阅自动更新", "Subscription refresh"))
        SupportText(tx("默认关闭。打开后按所选间隔在有网络且电量不低时刷新。失败会留下旧节点。", "Off by default. When on, refresh on the chosen interval if the network is up and the battery is not low. A failure keeps the old nodes."))
        SegmentedChoices(
            options = listOf(0 to tx("关闭", "Off"), 6 to tx("6 小时", "6 h"), 12 to tx("12 小时", "12 h"), 24 to tx("24 小时", "24 h")).map { (hours, label) -> hours.toString() to label },
            selected = state.subscriptionUpdateHours.toString(),
            onSelect = { onInterval(it.toInt()) },
        )

        SectionLabel(tx("高级设置", "Advanced settings"))
        MenuGroup(listOf(tx("路由、DNS、TLS 与核心", "Routing, DNS, TLS and core") to onOpenAdvanced))
    }
}

@Composable
fun AdvancedSettingsScreen(
    state: SessionUiState,
    onFakeIp: (Boolean) -> Unit,
    onDnsRace: (Boolean) -> Unit,
    onSplitDns: (Boolean) -> Unit,
    onTls: (String, Boolean, Boolean) -> Unit,
    onWebBlock: (Boolean) -> Unit,
    onShareLan: (Boolean) -> Unit,
    onFetchMode: (String) -> Unit,
    onUserAgent: (String) -> Unit,
    onUrlTestUrl: (String) -> Unit,
    onDnsUpstream: (String) -> Unit,
    onOpenRules: () -> Unit = {},
    onOpenSecurity: () -> Unit = {},
    onOpenChain: () -> Unit = {},
    onOpenPerformance: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BackButton(onBack)
        Text(tx("高级设置", "Advanced settings"), style = MaterialTheme.typography.headlineSmall)
        ToggleCard(
            listOf(
                ToggleSpec(
                    title = tx("Web 内容拦截", "Web content blocking"),
                    detail = tx(
                        "打开后拦截广告、恶意软件和钓鱼域名。只增减这三份托管规则集，你自己加的规则集不动。",
                        "Blocks ads, malware and phishing domains. Only the three managed rule sets change. Rule sets you added yourself stay.",
                    ),
                    checked = state.webContentBlocking,
                    onCheckedChange = onWebBlock,
                ),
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
                    title = tx("DNS 竞速", "DNS race"),
                    detail = tx("两条 DoH 同时问，谁先给出可用答案用谁。两条都加密，所以默认开启。", "Two DoH resolvers are asked together. Both are encrypted, so this is on by default."),
                    checked = state.dnsRace,
                    onCheckedChange = onDnsRace,
                ),
                ToggleSpec(
                    title = tx("分流 DNS", "Split DNS"),
                    detail = tx("需要已经下载的中国大陆域名规则集。国内域名问国内 DoH，其余问境外 DoH，两边看不到对方的查询。", "Needs the downloaded CN domain rule set. CN names go to a domestic DoH, everything else to a foreign DoH."),
                    checked = state.splitDns,
                    onCheckedChange = onSplitDns,
                ),
                ToggleSpec(
                    title = tx("局域网共享", "Share on LAN"),
                    detail = tx(
                        "默认关闭。打开后本机在局域网提供代理，端口 ${state.shareLanPort}。同一网络的设备才能连进来。",
                        "Off by default. When on, this device offers a proxy on the LAN at port ${state.shareLanPort}.",
                    ),
                    checked = state.shareLan,
                    onCheckedChange = onShareLan,
                ),
            ),
        )
        if (state.shareLan) {
            val lan = io.github.thethreedays.singboxclient.session.LanAddress.ipv4()
            SupportText(
                if (lan == null) tx("还没有读到局域网 IPv4。", "No LAN IPv4 address yet.")
                else tx("局域网地址 $lan:${state.shareLanPort}", "LAN address $lan:${state.shareLanPort}"),
            )
        }
        SectionLabel(phrase("订阅拉取"))
        SupportText(phrase("自动先直连，失败且隧道或本地代理可用时再走代理。仅直连和仅代理都不会偷偷改道。"))
        ChoiceFlow(
            options = listOf(
                FetchPolicy.AUTO to phrase("自动（直连失败改走代理）"),
                FetchPolicy.DIRECT to phrase("仅直连"),
                FetchPolicy.PROXY to phrase("仅走代理"),
            ),
            selected = state.subscriptionFetchMode,
            onSelect = onFetchMode,
        )
        SectionLabel(phrase("订阅 User-Agent"))
        SupportText(phrase("有的订阅按 User-Agent 返回不同格式。默认用本应用自己的标识。"))
        ChoiceFlow(
            options = listOf(
                FetchPolicy.UA_DEFAULT to phrase("默认"),
                FetchPolicy.UA_SINGBOX to "sing-box",
                FetchPolicy.UA_CLASH to "clash-meta",
            ),
            selected = state.subscriptionUserAgent,
            onSelect = onUserAgent,
        )
        SectionLabel(phrase("延迟探测地址"))
        SupportText(phrase("节点测速和自动最快都用这个 HTTPS 地址。非 HTTPS 会被拒绝。"))
        ChoiceFlow(
            options = listOf(
                LatencyEndpoint.GOOGLE to "Google",
                LatencyEndpoint.CLOUDFLARE to "Cloudflare",
                LatencyEndpoint.APPLE to "Apple",
            ),
            selected = state.urlTestUrl,
            onSelect = onUrlTestUrl,
        )
        var customProbe by remember(state.urlTestUrl) { mutableStateOf(state.urlTestUrl) }
        InputField(customProbe, { customProbe = it }, label = phrase("自定义 HTTPS 探测地址"), singleLine = true)
        TonalButton(phrase("使用这个探测地址")) { onUrlTestUrl(customProbe) }
        SectionLabel(phrase("加密 DNS"))
        SupportText(phrase("只接受 DoH 的 https:// 和 DoT 的 tls://。udp、明文 HTTP 和裸 IP 都会被拒绝。"))
        ChoiceFlow(
            options = listOf(
                DnsUpstream.CLOUDFLARE to "Cloudflare",
                DnsUpstream.QUAD9 to "Quad9",
                DnsUpstream.ALIDNS to "AliDNS",
                DnsUpstream.DNSPOD to "DNSPod",
            ),
            selected = state.dnsUpstream,
            onSelect = onDnsUpstream,
        )
        var customDns by remember(state.dnsUpstream) { mutableStateOf(state.dnsUpstream) }
        InputField(customDns, { customDns = it }, label = phrase("自定义 https:// 或 tls://"), singleLine = true)
        TonalButton(phrase("使用这个 DNS")) { onDnsUpstream(customDns) }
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
            ),
        )
        MenuGroup(
            listOf(
                tx("核心调优", "Core tuning") to onOpenPerformance,
            ),
        )
    }
}
