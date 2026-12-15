package io.github.thethreedays.singboxclient.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.thethreedays.singboxclient.session.SessionController
import io.github.thethreedays.singboxclient.session.SessionUiState
import io.github.thethreedays.singboxclient.subscription.ManualNode
import io.github.thethreedays.singboxclient.subscription.NodeDraft
import io.github.thethreedays.singboxclient.subscription.PolicyGroup
import io.github.thethreedays.singboxclient.subscription.Protocols
import io.github.thethreedays.singboxclient.subscription.QrCodec
import java.util.UUID
import java.util.concurrent.Executors

@Composable
fun LeakScreen(session: SessionController, state: SessionUiState, modifier: Modifier, onBack: () -> Unit) {
    val report by session.leakReport.collectAsStateWithLifecycle()
    var exitUrl by remember(state.leakExitUrl) { mutableStateOf(state.leakExitUrl) }
    var stun by remember(state.leakStunHost) { mutableStateOf(state.leakStunHost) }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tx("泄漏自检", "Leak check"), style = MaterialTheme.typography.headlineSmall)
        Text(tx(
            "检测会发出一次 HTTPS GET，没有 Cookie，也没有账号。STUN 只发一条没有用户名的 Binding。对方看到的是隧道出口 IP。请先连接。",
            "The check sends one HTTPS GET with no cookie and one STUN Binding with no username. The server sees the tunnel exit IP. Connect first.",
        ))
        Button(onClick = onBack) { Text(tx("返回", "Back")) }
        Button(onClick = session::checkLeaks, modifier = Modifier.fillMaxWidth()) { Text(tx("开始检测", "Run check")) }
        report?.let { Text(it) }
        OutlinedTextField(exitUrl, { exitUrl = it }, label = { Text(tx("出口 IP 地址", "Exit IP URL")) }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(stun, { stun = it }, label = { Text("STUN") }, modifier = Modifier.fillMaxWidth())
        Button(onClick = { session.setLeakEndpoints(exitUrl, stun, state.leakStunPort) }) { Text(tx("保存端点", "Save endpoints")) }
    }
}

@Composable
fun ChainScreen(state: SessionUiState, session: SessionController, modifier: Modifier, onBack: () -> Unit) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tx("链式代理", "Chain"), style = MaterialTheme.typography.headlineSmall)
        Text(tx(
            "上面是靠近手机的入口，下面是出口。每一跳都能看到下一跳的服务器地址。少于两跳时不写 detour。",
            "Top is the hop closest to the phone. Each hop can see the next server. Fewer than two hops does not set detour.",
        ))
        Button(onClick = onBack) { Text(tx("返回", "Back")) }
        state.chain.forEachIndexed { index, id ->
            val name = state.nodes.firstOrNull { it.id == id }?.name ?: id.take(8)
            Text("${index + 1}. $name")
        }
        state.nodes.forEach { node ->
            Button(onClick = { session.setChain(state.chain + node.id) }, modifier = Modifier.fillMaxWidth()) {
                Text(tx("加入 ${node.name}", "Add ${node.name}"))
            }
        }
        Button(onClick = { session.setChain(state.chain.dropLast(1)) }) { Text(tx("去掉最后一跳", "Remove last")) }
        Button(onClick = { session.setChain(emptyList()) }) { Text(tx("清空", "Clear")) }
    }
}

@Composable
fun GroupScreen(state: SessionUiState, session: SessionController, modifier: Modifier, onBack: () -> Unit) {
    var kind by remember { mutableStateOf(PolicyGroup.URLTEST) }
    var picked by remember { mutableStateOf(setOf<String>()) }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tx("策略组", "Policy groups"), style = MaterialTheme.typography.headlineSmall)
        Text(tx(
            "自动选最快用 urltest。故障转移是按顺序的 selector，测通的第一个作为默认。负载均衡在 sing-box 1.14.9 里没有对应出站，只会保存，不会写进配置。",
            "Fastest uses urltest. Fallback is an ordered selector. Load balance is not a sing-box 1.14.9 outbound, so it is stored and not written into the config.",
        ))
        Button(onClick = onBack) { Text(tx("返回", "Back")) }
        state.groups.forEach { group ->
            Text("${group.name} · ${group.kind} · ${group.members}")
            Button(onClick = { session.removeGroup(group.id) }) { Text(tx("删除", "Delete")) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(PolicyGroup.URLTEST to "urltest", PolicyGroup.FALLBACK to "fallback", PolicyGroup.LOAD_BALANCE to "balance").forEach { (value, label) ->
                FilterChip(selected = kind == value, onClick = { kind = value }, label = { Text(label) })
            }
        }
        state.nodes.forEach { node ->
            FilterChip(selected = node.id in picked, onClick = {
                picked = if (node.id in picked) picked - node.id else picked + node.id
            }, label = { Text(node.name) })
        }
        Button(onClick = {
            val id = UUID.randomUUID().toString().replace("-", "").take(16)
            session.saveGroup(PolicyGroup(id, kind, kind, picked.toList()))
            picked = emptySet()
        }) { Text(tx("添加组", "Add group")) }
    }
}

@Composable
fun ProfileScreen(state: SessionUiState, session: SessionController, modifier: Modifier, onBack: () -> Unit) {
    var name by remember { mutableStateOf("") }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tx("配置", "Profiles"), style = MaterialTheme.typography.headlineSmall)
        Text(tx("每份配置有自己的订阅、节点、规则和隧道开关。切换时如果隧道开着会先断开。", "Each profile has its own subscriptions, nodes, rules and tunnel settings. Switching disconnects an active tunnel."))
        Button(onClick = onBack) { Text(tx("返回", "Back")) }
        state.profiles.forEach { profile ->
            Text(if (profile.active) "● ${profile.name}" else profile.name)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { session.switchProfile(profile.id) }) { Text(tx("使用", "Use")) }
                Button(onClick = { session.deleteProfile(profile.id) }) { Text(tx("删除", "Delete")) }
            }
        }
        OutlinedTextField(name, { name = it }, label = { Text(tx("新配置名称", "New profile")) }, modifier = Modifier.fillMaxWidth())
        Button(onClick = { session.addProfile(name); name = "" }) { Text(tx("添加", "Add")) }
    }
}

@Composable
fun BackupScreen(session: SessionController, modifier: Modifier, onBack: () -> Unit) {
    val context = LocalContext.current
    var password by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<ByteArray?>(null) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val bytes = pending
        pending = null
        if (uri != null && bytes != null) {
            context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
        }
        bytes?.fill(0)
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@rememberLauncherForActivityResult
        session.importBackupFile(password, bytes)
        password = ""
    }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tx("加密备份", "Encrypted backup"), style = MaterialTheme.typography.headlineSmall)
        Text(tx(
            "用你的密码做 Argon2id，再用 AES-GCM 加密。文件由系统文件选择器保存，应用不上传。备份含节点密钥，不含面板令牌和流量历史。规则集文件要重新下载。",
            "Argon2id derives the key and AES-GCM encrypts the file. The system file picker stores it. The app does not upload it. Node secrets are included. Panel tokens and traffic history are not.",
        ))
        Button(onClick = onBack) { Text(tx("返回", "Back")) }
        OutlinedTextField(
            password,
            { password = it },
            label = { Text(tx("密码，至少 8 位", "Password, at least 8 characters")) },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = {
            val chars = password.toCharArray()
            pending = session.exportBackup(chars)
            export.launch("hangxian-backup.hxb")
        }, modifier = Modifier.fillMaxWidth()) { Text(tx("导出", "Export")) }
        Button(onClick = { import.launch(arrayOf("application/octet-stream", "*/*")) }, modifier = Modifier.fillMaxWidth()) {
            Text(tx("导入", "Import"))
        }
    }
}

@Composable
fun NodeEditor(session: SessionController, existing: String?, modifier: Modifier, onBack: () -> Unit) {
    val initial = remember(existing) { existing?.let(session::draft) ?: NodeDraft() }
    var draft by remember(existing) { mutableStateOf(initial) }
    var error by remember { mutableStateOf<String?>(null) }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tx("编辑节点", "Edit node"), style = MaterialTheme.typography.headlineSmall)
        Button(onClick = onBack) { Text(tx("返回", "Back")) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(Protocols.VLESS, Protocols.TROJAN, Protocols.HYSTERIA2, Protocols.TUIC, Protocols.SHADOWSOCKS, Protocols.WIREGUARD).forEach { protocol ->
                FilterChip(selected = draft.protocol == protocol, onClick = { draft = draft.copy(protocol = protocol) }, label = { Text(protocol) })
            }
        }
        field(draft.name, tx("名称", "Name")) { draft = draft.copy(name = it) }
        field(draft.server, tx("服务器", "Server")) { draft = draft.copy(server = it) }
        field(draft.port, tx("端口", "Port")) { draft = draft.copy(port = it) }
        field(draft.secret, if (draft.protocol == Protocols.WIREGUARD) tx("私钥", "Private key") else "UUID / ${tx("密码", "password")}") {
            draft = draft.copy(secret = it)
        }
        if (draft.protocol == Protocols.TUIC) field(draft.password, tx("密码", "Password")) { draft = draft.copy(password = it) }
        if (draft.protocol == Protocols.SHADOWSOCKS) field(draft.method, tx("加密", "Method")) { draft = draft.copy(method = it) }
        if (draft.protocol == Protocols.VLESS) {
            FilterChip(selected = draft.reality, onClick = { draft = draft.copy(reality = !draft.reality) }, label = { Text("Reality") })
            if (draft.reality) {
                field(draft.realityPublicKey, tx("公钥", "Public key")) { draft = draft.copy(realityPublicKey = it) }
                field(draft.realityShortId, "short id") { draft = draft.copy(realityShortId = it) }
                field(draft.sni, "SNI") { draft = draft.copy(sni = it) }
            }
        }
        if (draft.protocol == Protocols.WIREGUARD) {
            field(draft.peerPublicKey, tx("对端公钥", "Peer public key")) { draft = draft.copy(peerPublicKey = it) }
            field(draft.localAddress, tx("本地地址", "Local address")) { draft = draft.copy(localAddress = it) }
            field(draft.preSharedKey, tx("预共享密钥，可空", "Pre-shared key, optional")) { draft = draft.copy(preSharedKey = it) }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(onClick = {
            val problems = ManualNode.problems(draft)
            if (problems.isNotEmpty()) error = problems.first()
            else {
                session.saveManual(draft, existing)
                onBack()
            }
        }, modifier = Modifier.fillMaxWidth()) { Text(tx("保存", "Save")) }
    }
}

@Composable
private fun field(value: String, label: String, onChange: (String) -> Unit) {
    OutlinedTextField(value, onChange, label = { Text(label) }, modifier = Modifier.fillMaxWidth())
}

@Composable
fun QrShare(session: SessionController, nodeId: String, modifier: Modifier, onBack: () -> Unit) {
    var show by remember { mutableStateOf(false) }
    val link = remember(nodeId) { session.shareLink(nodeId) }
    Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tx("分享节点", "Share node"), style = MaterialTheme.typography.headlineSmall)
        Button(onClick = onBack) { Text(tx("返回", "Back")) }
        if (link == null) {
            Text(tx("这个协议没有分享链接。", "This protocol has no share link."))
        } else if (!show) {
            Button(onClick = { show = true }) { Text(tx("显示二维码", "Show QR")) }
        }
    }
    if (show && link != null) {
        AlertDialog(
            onDismissRequest = { show = false },
            title = { Text(tx("二维码里有密钥", "The QR contains the secret")) },
            text = { Text(tx("任何扫到它的人都能使用这个节点。不要截图发到聊天软件。", "Anyone who scans it can use the node. Do not post a screenshot.")) },
            confirmButton = {
                Button(onClick = { show = false }) { Text(tx("我知道了", "Understood")) }
            },
        )
        val grid = remember(link) { QrCodec.encode(link) }
        Canvas(Modifier.padding(16.dp).size(240.dp)) {
            val cell = size.minDimension / grid.size
            for (y in 0 until grid.size) {
                for (x in 0 until grid.size) {
                    if (!grid.dark[y * grid.size + x]) continue
                    drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell, cell))
                }
            }
        }
    }
}

@Composable
fun QrScan(onText: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tx("扫描二维码", "Scan QR"), style = MaterialTheme.typography.headlineSmall)
        Text(tx("解码在本机完成，图像不会上传。", "Decoding stays on this device. The image is not uploaded."))
        Button(onClick = onBack) { Text(tx("返回", "Back")) }
        if (!granted) {
            Button(onClick = { request.launch(Manifest.permission.CAMERA) }) { Text(tx("允许相机", "Allow camera")) }
        } else {
            CameraPreview(onText)
        }
    }
}

@Composable
private fun CameraPreview(onText: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    DisposableEffect(Unit) { onDispose { executor.shutdown() } }
    AndroidView(
        factory = { viewContext ->
            val previewView = PreviewView(viewContext)
            val providerFuture = ProcessCameraProvider.getInstance(viewContext)
            providerFuture.addListener({
                val provider = providerFuture.get()
                val preview = androidx.camera.core.Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
                val sent = java.util.concurrent.atomic.AtomicBoolean(false)
                val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                analysis.setAnalyzer(executor) { image ->
                    val text = try {
                        decodeFrame(image)
                    } catch (_: Exception) {
                        null
                    } finally {
                        image.close()
                    }
                    if (text != null && sent.compareAndSet(false, true)) {
                        ContextCompat.getMainExecutor(viewContext).execute { onText(text) }
                    }
                }
                provider.unbindAll()
                provider.bindToLifecycle(lifecycle, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            }, ContextCompat.getMainExecutor(context))
            previewView
        },
        modifier = Modifier.fillMaxWidth().height(320.dp),
    )
}

private fun decodeFrame(image: ImageProxy): String? {
    if (image.format != ImageFormat.YUV_420_888) return null
    val plane = image.planes[0]
    val width = image.width
    val height = image.height
    val rowStride = plane.rowStride
    val buffer = plane.buffer
    val y = ByteArray(width * height)
    val row = ByteArray(rowStride)
    for (line in 0 until height) {
        val start = line * rowStride
        if (start >= buffer.capacity()) break
        buffer.position(start)
        val count = minOf(rowStride, buffer.remaining())
        buffer.get(row, 0, count)
        System.arraycopy(row, 0, y, line * width, minOf(width, count))
    }
    return io.github.thethreedays.singboxclient.subscription.QrCodec.decodeLuminance(width, height, y)
}

@Composable
fun TrafficHistoryList(session: SessionController, state: SessionUiState, modifier: Modifier) {
    val days by session.trafficDays.collectAsStateWithLifecycle()
    if (days.isEmpty()) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(tx("最近几天", "Recent days"), style = MaterialTheme.typography.titleMedium)
        days.forEach { (day, nodes) ->
            val up = nodes.values.sumOf { it.up }
            val down = nodes.values.sumOf { it.down }
            Text("$day  ↑ ${formatBytes(up)}  ↓ ${formatBytes(down)}")
            nodes.entries.take(3).forEach { (id, amount) ->
                val name = state.nodes.firstOrNull { it.id == id }?.name ?: tx("其他", "Other")
                Text("  $name  ↑ ${formatBytes(amount.up)} ↓ ${formatBytes(amount.down)}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Suppress("unused")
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
