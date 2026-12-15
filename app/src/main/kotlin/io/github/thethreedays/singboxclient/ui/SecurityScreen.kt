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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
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
    val context = LocalContext.current
    var pin by rememberSaveable { mutableStateOf("") }
    var confirmWipe by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { session.refreshSecurity() }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tx("安全", "Security"), style = MaterialTheme.typography.headlineSmall)
        Button(onClick = onBack) { Text(tx("返回", "Back")) }
        Text(if (state.alwaysOn) tx("始终开启的 VPN：已指向航道", "Always-on VPN: this app") else tx("始终开启的 VPN：还没指向航道", "Always-on VPN: not this app"))
        Text(if (state.blockWithoutVpn) tx("未连接时阻断：已打开", "Block without VPN: on") else tx("未连接时阻断：没打开", "Block without VPN: off"))
        Text(tx("这两项在系统设置里。打开之后，航道没连上时系统不会放行其他连接。", "Both live in system settings. When they are on, nothing bypasses this app while it is disconnected."))
        Button(onClick = { context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) }, modifier = Modifier.fillMaxWidth()) {
            Text(tx("打开 VPN 设置", "Open VPN settings"))
        }
        ToggleRow(tx("分流 DNS", "Split DNS"), tx("需要已经下载的中国大陆域名规则集。国内域名问国内 DoH，其余问境外 DoH，两边看不到对方的查询。", "Needs the downloaded CN domain rule set. CN names go to a domestic DoH, everything else to a foreign DoH."), state.splitDns, session::setSplitDns)
        ToggleRow(tx("TLS 分片", "TLS fragment"), tx("改变握手外形。默认关闭，有的服务器会因此断开。", "Changes the handshake shape. Off by default; some servers will disconnect."), state.tlsFragment) {
            session.setEvasion(it, state.recordFragment, state.muxPadding, state.blockQuic, state.portHop)
        }
        ToggleRow(tx("记录分片", "Record fragment"), tx("把 TLS 记录拆开。同样默认关闭。", "Splits TLS records. Also off by default."), state.recordFragment) {
            session.setEvasion(state.tlsFragment, it, state.muxPadding, state.blockQuic, state.portHop)
        }
        ToggleRow(tx("多路复用填充", "Mux padding"), tx("只加在 TCP 代理上。", "TCP proxies only."), state.muxPadding) {
            session.setEvasion(state.tlsFragment, state.recordFragment, it, state.blockQuic, state.portHop)
        }
        ToggleRow(tx("端口跳跃", "Port hopping"), tx("只用节点链接里已经写明的端口范围，不猜一段端口。", "Uses only the range already in the node link."), state.portHop) {
            session.setEvasion(state.tlsFragment, state.recordFragment, state.muxPadding, state.blockQuic, it)
        }
        ToggleRow(tx("阻断 QUIC", "Block QUIC"), tx("拦住 UDP 443，让浏览器改走 TCP。DNS 不受影响。", "Blocks UDP 443 so browsers fall back to TCP. DNS is untouched."), state.blockQuic) {
            session.setEvasion(state.tlsFragment, state.recordFragment, state.muxPadding, it, state.portHop)
        }
        if (state.captivePortal) {
            Button(onClick = session::openPortal, modifier = Modifier.fillMaxWidth()) { Text(tx("登录网络门户", "Open captive portal")) }
        }
        state.integrityWarnings.forEach { Text(it, color = MaterialTheme.colorScheme.error) }
        if (state.integrityWarnings.isEmpty()) Text(tx("没有发现签名、root 或注入的警告。这些检查只提醒，不阻止使用。", "No signature, root, or hook warning. These checks only warn."))
        SecretInput {
            OutlinedTextField(
                pin,
                { pin = it.filter(Char::isDigit).take(12) },
                label = { Text(tx("胁迫密码", "Duress PIN")) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Button(onClick = { session.setDuressPin(pin); pin = "" }, modifier = Modifier.fillMaxWidth()) { Text(tx("保存胁迫密码", "Save duress PIN")) }
        if (!confirmWipe) {
            Button(onClick = { confirmWipe = true }, modifier = Modifier.fillMaxWidth()) { Text(tx("清除全部数据", "Wipe everything")) }
        } else {
            Text(tx("这会删除订阅、节点密钥、面板令牌和流量记录，并且断开隧道。", "This deletes subscriptions, node secrets, the panel token and traffic history, and disconnects."))
            Button(onClick = session::panicWipe, modifier = Modifier.fillMaxWidth()) { Text(tx("确认清除", "Confirm wipe")) }
        }
    }
}

@Composable
fun DuressUnlock(session: SessionController, onBack: () -> Unit) {
    var pin by rememberSaveable { mutableStateOf("") }
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tx("如果有人强迫你打开应用，输入胁迫密码会清除数据，而不是解锁。", "If someone forces you to open the app, the duress PIN wipes data instead of unlocking."))
        SecretInput {
            OutlinedTextField(
                pin,
                { pin = it.filter(Char::isDigit).take(12) },
                label = { Text(tx("胁迫密码", "Duress PIN")) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            )
        }
        Button(onClick = {
            if (!session.submitDuress(pin)) pin = ""
        }) { Text(tx("确认", "Confirm")) }
        Button(onClick = onBack) { Text(tx("返回", "Back")) }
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
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tx("性能", "Performance"), style = MaterialTheme.typography.headlineSmall)
        Button(onClick = onBack) { Text(tx("返回", "Back")) }
        Text(tx("自动选择同时看延迟、丢包、抖动和测到的下行。接近的节点不会来回换。", "Auto-select uses latency, loss, jitter and measured download. Close nodes stay put."))
        Button(onClick = session::runSpeedTest, modifier = Modifier.fillMaxWidth()) { Text(tx("测下行", "Test download")) }
        Text(tx("测速只在隧道连着时进行，请求发给 speed.cloudflare.com。", "The test runs only while connected, and asks speed.cloudflare.com."))
        ToggleRow("TCP Fast Open", tx("默认关闭。有的网络会把这种握手丢掉。", "Off by default. Some networks drop this handshake."), state.tcpFastOpen) {
            session.setCoreTuning(it, state.multipathTcp, state.hysteriaUpMbps, state.hysteriaDownMbps)
        }
        ToggleRow("Multipath TCP", tx("默认关闭。需要系统和路径都支持。", "Off by default. Needs support from the OS and the path."), state.multipathTcp) {
            session.setCoreTuning(state.tcpFastOpen, it, state.hysteriaUpMbps, state.hysteriaDownMbps)
        }
        Text(tx("Hysteria2 上行 ${state.hysteriaUpMbps} Mbps，下行 ${state.hysteriaDownMbps} Mbps。0 表示不写，用核心默认。", "Hysteria2 up ${state.hysteriaUpMbps} Mbps, down ${state.hysteriaDownMbps} Mbps. 0 omits the field."))
        Button(onClick = { session.setCoreTuning(state.tcpFastOpen, state.multipathTcp, 50, 200) }) { Text("50 / 200") }
        Button(onClick = { session.setCoreTuning(state.tcpFastOpen, state.multipathTcp, 0, 0) }) { Text(tx("不限制", "Unset")) }
        Text(tx("换 Wi-Fi 和蜂窝时会重连。不读取网络名称。", "Switching between Wi-Fi and cellular reconnects. The network name is not read."))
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
