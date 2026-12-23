package io.github.thethreedays.singboxclient.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.thethreedays.singboxclient.session.SessionController
import io.github.thethreedays.singboxclient.session.SessionUiState

@Composable
fun OnboardingScreen(session: SessionController) {
    OnboardingPage(session::completeOnboarding)
}

@Composable
internal fun OnboardingPage(onDone: () -> Unit) {
    var step by remember { mutableIntStateOf(0) }
    val titles = listOf(
        tx("流量只有在你连接之后\n才离开这台设备", "Traffic leaves this device only after you connect"),
        tx("导入订阅或节点链接", "Import a subscription or a node link"),
        tx("连接之后可以随时断开", "You can disconnect at any time"),
    )
    val bodies = listOf(
        tx("默认全隧道、加密 DNS、防截屏。没有遥测。", "Full tunnel, encrypted DNS and a secure screen are the defaults. There is no telemetry."),
        tx("可以从分享菜单送进来。只接受 https、sing-box、clash 和节点协议。", "Share sheets are accepted. Only https, sing-box, clash and node schemes."),
        tx("开机自动连接和不可信网络自动连接都是关着的。", "Auto-connect on boot and on untrusted networks stays off."),
    )
    Column(
        Modifier.fillMaxSize().padding(24.dp).semantics { contentDescription = titles[step] },
    ) {
        Text(tx("开始使用", "Get started"), style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(12.dp))
        // 三步用圆点表示进度。「跳过」改成文字按钮，避免和「下一步」一样重。
        StepDots(step)
        Spacer(Modifier.height(24.dp))
        Text(titles[step], style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(12.dp))
        SupportText(bodies[step])
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                OnboardingMark()
                Spacer(Modifier.height(12.dp))
                SupportText(
                    if (step == 0) tx("未连接，流量留在本机", "Disconnected. Traffic stays on this device.")
                    else titles[step],
                )
            }
        }
        if (step < 2) {
            PrimaryButton(tx("下一步", "Next")) { step += 1 }
        } else {
            PrimaryButton(tx("完成", "Done"), onClick = onDone)
        }
        TextButton(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
            Text(tx("跳过", "Skip"), color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun OnboardingMark() {
    val color = MaterialTheme.colorScheme.primary
    val container = MaterialTheme.colorScheme.primaryContainer
    val hairline = MaterialTheme.colorScheme.outlineVariant
    Box(Modifier.size(188.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(188.dp)) {
            val radius = size.minDimension / 2f - 2.dp.toPx()
            drawCircle(color = hairline, radius = radius, style = Stroke(width = 1.dp.toPx()))
            drawCircle(color = container, radius = radius * 0.78f)
            drawCircle(color = color.copy(alpha = 0.25f), radius = radius * 0.78f, style = Stroke(width = 1.2.dp.toPx()))
        }
        Surface(
            modifier = Modifier.size(88.dp),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            border = androidx.compose.foundation.BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(HangxianIcons.Lock, contentDescription = null, tint = color, modifier = Modifier.size(28.dp))
            }
        }
    }
}

@Composable
private fun StepDots(step: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(3) { index ->
            val active = index == step
            Box(
                Modifier
                    .size(width = if (active) 20.dp else 8.dp, height = 4.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
            )
        }
    }
}

@Composable
fun DailyScreen(session: SessionController, state: SessionUiState, modifier: Modifier, onBack: () -> Unit) {
    DailyPage(
        state = state,
        onBack = onBack,
        onAutoConnect = session::setAutoConnect,
        onAddRule = { session.addCustomRule(it, "block") },
        onAddHost = session::addHost,
        onRaw = session::setRawConfig,
        onUpload = session::uploadWebDav,
        onCrashLog = session::exportCrashLog,
        modifier = modifier,
    )
}

@Composable
internal fun DailyPage(
    state: SessionUiState,
    onBack: () -> Unit,
    onAutoConnect: (Boolean, Boolean) -> Unit,
    onAddRule: (String) -> Unit,
    onAddHost: (String, String) -> Unit,
    onRaw: (Boolean, String) -> Unit,
    onUpload: (String, CharArray) -> Unit,
    onCrashLog: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var rule by remember { mutableStateOf("") }
    var hostName by remember { mutableStateOf("") }
    var hostIp by remember { mutableStateOf("") }
    var raw by remember { mutableStateOf("") }
    var webdav by remember { mutableStateOf("https://") }
    var webdavPassword by remember { mutableStateOf("") }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BackButton(onBack)
        Text(tx("日常", "Daily"), style = MaterialTheme.typography.headlineSmall)
        ToggleCard(
            listOf(
                ToggleSpec(tx("开机连接", "Connect on boot"), tx("默认关闭。", "Off by default."), state.autoConnectBoot) {
                    onAutoConnect(it, state.autoConnectUntrusted)
                },
                ToggleSpec(tx("不可信网络时连接", "Connect on untrusted networks"), tx("看系统的可信标记，不看 Wi-Fi 名称。", "Uses the trusted capability, not the Wi-Fi name."), state.autoConnectUntrusted) {
                    onAutoConnect(state.autoConnectBoot, it)
                },
            ),
        )
        SectionLabel(tx("拦截规则", "Block rules"))
        InputField(rule, { rule = it }, label = tx("域名或 IP 走拦截", "Domain or IP to block"), singleLine = true)
        TonalButton(tx("添加拦截", "Add block")) { onAddRule(rule); rule = "" }
        SectionLabel(tx("主机覆盖", "Host override"))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            InputField(hostName, { hostName = it }, label = tx("主机名", "Host"), singleLine = true, modifier = Modifier.weight(1f))
            InputField(hostIp, { hostIp = it }, label = "IP", singleLine = true, modifier = Modifier.weight(1f))
        }
        TonalButton(tx("添加主机覆盖", "Add host override")) { onAddHost(hostName, hostIp); hostName = ""; hostIp = "" }
        SectionLabel(tx("原始配置", "Raw config"))
        Notice(
            tx("原始配置默认关闭。打开后仍拒绝 insecure，但其他安全默认可以被这份 JSON 绕过。", "Raw config is off. Turning it on still rejects insecure, but the JSON can bypass the other defaults."),
            icon = HangxianIcons.Shield,
        )
        InputField(raw, { raw = it }, label = tx("原始 JSON", "Raw JSON"), minLines = 4)
        ToggleCard(
            listOf(
                ToggleSpec(tx("使用原始配置", "Use raw config"), tx("关闭时忽略上面的文本。", "While off, the text is ignored."), state.useRawConfig) {
                    onRaw(it, raw)
                },
            ),
        )
        InputField(webdav, { webdav = it }, label = "WebDAV", singleLine = true)
        InputField(webdavPassword, { webdavPassword = it }, label = tx("加密密码，不会发给服务器", "Encryption password, not sent"), singleLine = true)
        TonalButton(tx("上传加密备份", "Upload encrypted backup")) {
            val password = webdavPassword.toCharArray()
            webdavPassword = ""
            onUpload(webdav, password)
        }
        TonalButton(tx("查看已脱敏的崩溃记录", "Show redacted crash log"), onClick = onCrashLog)
        SupportText(tx("电视上用的是同一套界面，按钮可以获得焦点。没有单独的电视布局。", "Android TV uses this same screen. Buttons can take focus. There is no separate TV layout."))
    }
}
