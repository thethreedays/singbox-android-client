package io.github.thethreedays.singboxclient.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import android.provider.Settings
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.thethreedays.singboxclient.session.SessionController
import io.github.thethreedays.singboxclient.session.SessionUiState

@Composable
fun SecurityScreen(session: SessionController, state: SessionUiState, modifier: Modifier, onBack: () -> Unit) {
    LaunchedEffect(Unit) { session.refreshSecurity() }
    SecurityPage(
        state = state,
        onBack = onBack,
        onSplitDns = session::setSplitDns,
        onEvasion = session::setEvasion,
        onOpenPortal = session::openPortal,
        onDuress = session::setDuressPin,
        onWipe = session::panicWipe,
        modifier = modifier,
    )
}

@Composable
internal fun SecurityPage(
    state: SessionUiState,
    onBack: () -> Unit,
    onSplitDns: (Boolean) -> Unit,
    onEvasion: (Boolean, Boolean, Boolean, Boolean, Boolean) -> Unit,
    onOpenPortal: () -> Unit,
    onDuress: (String) -> Unit,
    onWipe: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var pin by rememberSaveable { mutableStateOf("") }
    var confirmWipe by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BackButton(onBack)
        Text(tx("安全", "Security"), style = MaterialTheme.typography.headlineSmall)
        GroupCard(contentPadding = PaddingValues(16.dp)) {
            StatusLine(
                tx("始终开启的 VPN", "Always-on VPN"),
                if (state.alwaysOn) tx("已指向航道", "This app") else tx("还没指向航道", "Not this app"),
                warn = !state.alwaysOn,
            )
            StatusLine(
                tx("未连接时阻断", "Block without VPN"),
                if (state.blockWithoutVpn) tx("已打开", "On") else tx("没打开", "Off"),
                warn = !state.blockWithoutVpn,
            )
            SupportText(
                tx("这两项在系统设置里。打开之后，航道没连上时系统不会放行其他连接。", "Both live in system settings. When they are on, nothing bypasses this app while it is disconnected."),
                modifier = Modifier.padding(top = 8.dp),
            )
            PrimaryButton(tx("打开 VPN 设置", "Open VPN settings"), modifier = Modifier.padding(top = 12.dp)) {
                context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS))
            }
        }
        SectionLabel(tx("连接加固", "Hardening"))
        ToggleCard(
            listOf(
                ToggleSpec(tx("分流 DNS", "Split DNS"), tx("需要已经下载的中国大陆域名规则集。国内域名问国内 DoH，其余问境外 DoH，两边看不到对方的查询。", "Needs the downloaded CN domain rule set. CN names go to a domestic DoH, everything else to a foreign DoH."), state.splitDns, onSplitDns),
                ToggleSpec(tx("TLS 分片", "TLS fragment"), tx("改变握手外形。默认关闭，有的服务器会因此断开。", "Changes the handshake shape. Off by default; some servers will disconnect."), state.tlsFragment) {
                    onEvasion(it, state.recordFragment, state.muxPadding, state.blockQuic, state.portHop)
                },
                ToggleSpec(tx("记录分片", "Record fragment"), tx("把 TLS 记录拆开。同样默认关闭。", "Splits TLS records. Also off by default."), state.recordFragment) {
                    onEvasion(state.tlsFragment, it, state.muxPadding, state.blockQuic, state.portHop)
                },
                ToggleSpec(tx("多路复用填充", "Mux padding"), tx("只加在 TCP 代理上。", "TCP proxies only."), state.muxPadding) {
                    onEvasion(state.tlsFragment, state.recordFragment, it, state.blockQuic, state.portHop)
                },
                ToggleSpec(tx("端口跳跃", "Port hopping"), tx("只用节点链接里已经写明的端口范围，不猜一段端口。", "Uses only the range already in the node link."), state.portHop) {
                    onEvasion(state.tlsFragment, state.recordFragment, state.muxPadding, state.blockQuic, it)
                },
                ToggleSpec(tx("阻断 QUIC", "Block QUIC"), tx("拦住 UDP 443，让浏览器改走 TCP。DNS 不受影响。", "Blocks UDP 443 so browsers fall back to TCP. DNS is untouched."), state.blockQuic) {
                    onEvasion(state.tlsFragment, state.recordFragment, state.muxPadding, it, state.portHop)
                },
            ),
        )
        if (state.captivePortal) {
            PrimaryButton(tx("登录网络门户", "Open captive portal"), onClick = onOpenPortal)
        }
        state.integrityWarnings.forEach { Text(it, color = MaterialTheme.colorScheme.error) }
        if (state.integrityWarnings.isEmpty()) {
            SupportText(tx("没有发现签名、root 或注入的警告。这些检查只提醒，不阻止使用。", "No signature, root, or hook warning. These checks only warn."))
        }
        SecretInput {
            InputField(
                pin,
                { pin = it.filter(Char::isDigit).take(12) },
                label = tx("胁迫密码", "Duress PIN"),
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            )
        }
        TonalButton(tx("保存胁迫密码", "Save duress PIN")) {
            onDuress(pin)
            pin = ""
        }
        if (!confirmWipe) {
            DangerButton(tx("清除全部数据", "Wipe everything")) { confirmWipe = true }
        } else {
            SupportText(tx("这会删除订阅、节点密钥、面板令牌和流量记录，并且断开隧道。", "This deletes subscriptions, node secrets, the panel token and traffic history, and disconnects."))
            DangerButton(tx("确认清除", "Confirm wipe"), onClick = onWipe)
        }
    }
}

@Composable
private fun StatusLine(label: String, value: String, warn: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.titleSmall)
        Text(
            value,
            style = MaterialTheme.typography.labelLarge,
            color = if (warn) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
fun DuressUnlock(session: SessionController, onBack: () -> Unit) {
    var pin by rememberSaveable { mutableStateOf("") }
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(tx("如果有人强迫你打开应用，输入胁迫密码会清除数据，而不是解锁。", "If someone forces you to open the app, the duress PIN wipes data instead of unlocking."))
        SecretInput {
            InputField(
                pin,
                { pin = it.filter(Char::isDigit).take(12) },
                label = tx("胁迫密码", "Duress PIN"),
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            )
        }
        PrimaryButton(tx("确认", "Confirm")) {
            if (!session.submitDuress(pin)) pin = ""
        }
        BackButton(onBack)
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SecretInput(content: @Composable () -> Unit) {
    InterceptPlatformTextInput(
        interceptor = { request, next ->
            next.startInputMethod(object : PlatformTextInputMethodRequest {
                override fun createInputConnection(outAttributes: EditorInfo): InputConnection {
                    val connection = request.createInputConnection(outAttributes)
                    outAttributes.imeOptions = outAttributes.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                    outAttributes.inputType = outAttributes.inputType or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                    return connection
                }
            })
        },
        content = content,
    )
}

@Composable
fun PerformanceScreen(session: SessionController, state: SessionUiState, modifier: Modifier, onBack: () -> Unit) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BackButton(onBack)
        Text(tx("性能", "Performance"), style = MaterialTheme.typography.headlineSmall)
        SupportText(tx("自动选择同时看延迟、丢包、抖动和测到的下行。接近的节点不会来回换。", "Auto-select uses latency, loss, jitter and measured download. Close nodes stay put."))
        PrimaryButton(tx("测下行", "Test download"), onClick = session::runSpeedTest)
        SupportText(tx("测速只在隧道连着时进行，请求发给 speed.cloudflare.com。", "The test runs only while connected, and asks speed.cloudflare.com."))
        ToggleCard(
            listOf(
                ToggleSpec("TCP Fast Open", tx("默认关闭。有的网络会把这种握手丢掉。", "Off by default. Some networks drop this handshake."), state.tcpFastOpen) {
                    session.setCoreTuning(it, state.multipathTcp, state.hysteriaUpMbps, state.hysteriaDownMbps)
                },
                ToggleSpec("Multipath TCP", tx("默认关闭。需要系统和路径都支持。", "Off by default. Needs support from the OS and the path."), state.multipathTcp) {
                    session.setCoreTuning(state.tcpFastOpen, it, state.hysteriaUpMbps, state.hysteriaDownMbps)
                },
            ),
        )
        SupportText(tx("Hysteria2 上行 ${state.hysteriaUpMbps} Mbps，下行 ${state.hysteriaDownMbps} Mbps。0 表示不写，用核心默认。", "Hysteria2 up ${state.hysteriaUpMbps} Mbps, down ${state.hysteriaDownMbps} Mbps. 0 omits the field."))
        TonalButton("50 / 200") { session.setCoreTuning(state.tcpFastOpen, state.multipathTcp, 50, 200) }
        TonalButton(tx("不限制", "Unset")) { session.setCoreTuning(state.tcpFastOpen, state.multipathTcp, 0, 0) }
        SupportText(tx("换 Wi-Fi 和蜂窝时会重连。不读取网络名称。", "Switching between Wi-Fi and cellular reconnects. The network name is not read."))
    }
}

object ClipboardHygiene {
    fun clear(clipboard: ClipboardManager) {
        if (Build.VERSION.SDK_INT >= 28) clipboard.clearPrimaryClip()
    }

    fun sensitive(label: String, text: String): ClipData {
        val clip = ClipData.newPlainText(label, text)
        if (Build.VERSION.SDK_INT >= 33) {
            val extras = PersistableBundle()
            extras.putBoolean("android.content.extra.IS_SENSITIVE", true)
            clip.description.extras = extras
        }
        return clip
    }
}
