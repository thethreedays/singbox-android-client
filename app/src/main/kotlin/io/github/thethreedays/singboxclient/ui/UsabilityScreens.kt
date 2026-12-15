package io.github.thethreedays.singboxclient.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.thethreedays.singboxclient.session.SessionController
import io.github.thethreedays.singboxclient.session.SessionUiState

@Composable
fun OnboardingScreen(session: SessionController) {
    var step by remember { mutableIntStateOf(0) }
    val titles = listOf(
        tx("流量只在你连接之后才离开这台设备", "Traffic leaves this device only after you connect"),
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
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(tx("开始使用", "Get started"), style = MaterialTheme.typography.headlineSmall)
        Text(titles[step], style = MaterialTheme.typography.titleLarge)
        Text(bodies[step])
        if (step < 2) {
            Button(onClick = { step += 1 }, modifier = Modifier.fillMaxWidth()) { Text(tx("下一步", "Next")) }
        } else {
            Button(onClick = session::completeOnboarding, modifier = Modifier.fillMaxWidth()) { Text(tx("完成", "Done")) }
        }
        Button(onClick = session::completeOnboarding, modifier = Modifier.fillMaxWidth()) { Text(tx("跳过", "Skip")) }
    }
}

@Composable
fun DailyScreen(session: SessionController, state: SessionUiState, modifier: Modifier, onBack: () -> Unit) {
    var rule by remember { mutableStateOf("") }
    var hostName by remember { mutableStateOf("") }
    var hostIp by remember { mutableStateOf("") }
    var raw by remember { mutableStateOf("") }
    var webdav by remember { mutableStateOf("https://") }
    var webdavPassword by remember { mutableStateOf("") }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tx("日常", "Daily"), style = MaterialTheme.typography.headlineSmall)
        Button(onClick = onBack) { Text(tx("返回", "Back")) }
        ToggleRow(tx("开机连接", "Connect on boot"), tx("默认关闭。", "Off by default."), state.autoConnectBoot) {
            session.setAutoConnect(it, state.autoConnectUntrusted)
        }
        ToggleRow(tx("不可信网络时连接", "Connect on untrusted networks"), tx("看系统的可信标记，不看 Wi-Fi 名称。", "Uses the trusted capability, not the Wi-Fi name."), state.autoConnectUntrusted) {
            session.setAutoConnect(state.autoConnectBoot, it)
        }
        OutlinedTextField(rule, { rule = it }, label = { Text(tx("域名或 IP 走拦截", "Domain or IP to block")) }, modifier = Modifier.fillMaxWidth())
        Button(onClick = { session.addCustomRule(rule, "block"); rule = "" }) { Text(tx("添加拦截", "Add block")) }
        OutlinedTextField(hostName, { hostName = it }, label = { Text(tx("主机名", "Host")) }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(hostIp, { hostIp = it }, label = { Text("IP") }, modifier = Modifier.fillMaxWidth())
        Button(onClick = { session.addHost(hostName, hostIp); hostName = ""; hostIp = "" }) { Text(tx("添加主机覆盖", "Add host override")) }
        Text(tx("原始配置默认关闭。打开后仍拒绝 insecure，但其他安全默认可以被这份 JSON 绕过。", "Raw config is off. Turning it on still rejects insecure, but the JSON can bypass the other defaults."))
        OutlinedTextField(raw, { raw = it }, label = { Text(tx("原始 JSON", "Raw JSON")) }, modifier = Modifier.fillMaxWidth())
        ToggleRow(tx("使用原始配置", "Use raw config"), tx("关闭时忽略上面的文本。", "While off, the text is ignored."), state.useRawConfig) {
            session.setRawConfig(it, raw)
        }
        OutlinedTextField(webdav, { webdav = it }, label = { Text("WebDAV") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(webdavPassword, { webdavPassword = it }, label = { Text(tx("加密密码，不会发给服务器", "Encryption password, not sent")) }, modifier = Modifier.fillMaxWidth())
        Button(onClick = {
            val password = webdavPassword.toCharArray()
            webdavPassword = ""
            session.uploadWebDav(webdav, password)
        }) { Text(tx("上传加密备份", "Upload encrypted backup")) }
        Button(onClick = session::exportCrashLog) { Text(tx("查看已脱敏的崩溃记录", "Show redacted crash log")) }
        Text(tx("电视上用的是同一套界面，按钮可以获得焦点。没有单独的电视布局。", "Android TV uses this same screen. Buttons can take focus. There is no separate TV layout."))
    }
}
