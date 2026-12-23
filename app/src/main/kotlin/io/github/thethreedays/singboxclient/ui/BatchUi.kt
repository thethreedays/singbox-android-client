@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import io.github.thethreedays.singboxclient.subscription.ShareLinkEncoder
import androidx.compose.material3.Surface
import java.util.UUID
import java.util.concurrent.Executors

@Composable
fun LeakScreen(session: SessionController, state: SessionUiState, modifier: Modifier, onBack: () -> Unit) {
    val report by session.leakReport.collectAsStateWithLifecycle()
    var exitUrl by remember(state.leakExitUrl) { mutableStateOf(state.leakExitUrl) }
    var stun by remember(state.leakStunHost) { mutableStateOf(state.leakStunHost) }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BackButton(onBack)
        Text(tx("泄漏自检", "Leak check"), style = MaterialTheme.typography.headlineSmall)
        SupportText(tx(
            "检测会发出一次 HTTPS GET，没有 Cookie，也没有账号。STUN 只发一条没有用户名的 Binding。对方看到的是隧道出口 IP。请先连接。",
            "The check sends one HTTPS GET with no cookie and one STUN Binding with no username. The server sees the tunnel exit IP. Connect first.",
        ))
        PrimaryButton(tx("开始检测", "Run check"), onClick = session::checkLeaks)
        report?.let { Notice(phrase(it)) }
        InputField(exitUrl, { exitUrl = it }, label = tx("出口 IP 地址", "Exit IP URL"), singleLine = true)
        InputField(stun, { stun = it }, label = "STUN", singleLine = true)
        TonalButton(tx("保存端点", "Save endpoints")) { session.setLeakEndpoints(exitUrl, stun, state.leakStunPort) }
    }
}

@Composable
fun ChainScreen(state: SessionUiState, session: SessionController, modifier: Modifier, onBack: () -> Unit) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BackButton(onBack)
        Text(tx("链式代理", "Chain"), style = MaterialTheme.typography.headlineSmall)
        SupportText(tx(
            "上面是靠近手机的入口，下面是出口。每一跳都能看到下一跳的服务器地址。少于两跳时不写 detour。",
            "Top is the hop closest to the phone. Each hop can see the next server. Fewer than two hops does not set detour.",
        ))
        if (state.chain.isNotEmpty()) {
            GroupCard(contentPadding = PaddingValues(16.dp)) {
                state.chain.forEachIndexed { index, id ->
                    val name = state.nodes.firstOrNull { it.id == id }?.name ?: id.take(8)
                    Text("${index + 1}. $name", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        state.nodes.forEach { node ->
            TonalButton(tx("加入 ${node.name}", "Add ${node.name}")) { session.setChain(state.chain + node.id) }
        }
        TonalButton(tx("去掉最后一跳", "Remove last")) { session.setChain(state.chain.dropLast(1)) }
        TonalButton(tx("清空", "Clear")) { session.setChain(emptyList()) }
    }
}

@Composable
fun GroupScreen(state: SessionUiState, session: SessionController, modifier: Modifier, onBack: () -> Unit) {
    var kind by remember { mutableStateOf(PolicyGroup.URLTEST) }
    var picked by remember { mutableStateOf(setOf<String>()) }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BackButton(onBack)
        Text(tx("策略组", "Policy groups"), style = MaterialTheme.typography.headlineSmall)
        SupportText(tx(
            "自动选最快用 urltest。故障转移是按顺序的 selector，测通的第一个作为默认。负载均衡在 sing-box 1.14.9 里没有对应出站，只会保存，不会写进配置。",
            "Fastest uses urltest. Fallback is an ordered selector. Load balance is not a sing-box 1.14.9 outbound, so it is stored and not written into the config.",
        ))
        PrimaryButton(tx("启用自动最快", "Use auto fastest")) { session.activateStrategy(PolicyGroup.URLTEST) }
        TonalButton(tx("启用自动故障转移", "Use auto failover")) { session.activateStrategy(PolicyGroup.FALLBACK) }
        state.groups.forEach { group ->
            GroupCard(contentPadding = PaddingValues(16.dp)) {
                Text("${group.name} · ${group.kind} · ${group.members}", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { session.removeGroup(group.id) }) { Text(tx("删除", "Delete")) }
            }
        }
        ChoiceFlow(
            listOf(PolicyGroup.URLTEST to "urltest", PolicyGroup.FALLBACK to "fallback", PolicyGroup.LOAD_BALANCE to "balance"),
            kind,
        ) { kind = it }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            state.nodes.forEach { node ->
                SoftChip(node.name, node.id in picked) {
                    picked = if (node.id in picked) picked - node.id else picked + node.id
                }
            }
        }
        PrimaryButton(tx("添加组", "Add group")) {
            val id = UUID.randomUUID().toString().replace("-", "").take(16)
            session.saveGroup(PolicyGroup(id, kind, kind, picked.toList()))
            picked = emptySet()
        }
    }
}

@Composable
fun ProfileScreen(state: SessionUiState, session: SessionController, modifier: Modifier, onBack: () -> Unit) {
    var name by remember { mutableStateOf("") }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BackButton(onBack)
        Text(tx("配置", "Profiles"), style = MaterialTheme.typography.headlineSmall)
        SupportText(tx("每份配置有自己的订阅、节点、规则和隧道开关。切换时如果隧道开着会先断开。", "Each profile has its own subscriptions, nodes, rules and tunnel settings. Switching disconnects an active tunnel."))
        state.profiles.forEach { profile ->
            GroupCard(contentPadding = PaddingValues(16.dp)) {
                Text(if (profile.active) "● ${profile.name}" else profile.name, style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { session.switchProfile(profile.id) }) { Text(tx("使用", "Use")) }
                    TextButton(onClick = { session.deleteProfile(profile.id) }) { Text(tx("删除", "Delete")) }
                }
            }
        }
        InputField(name, { name = it }, label = tx("新配置名称", "New profile"), singleLine = true)
        PrimaryButton(tx("添加", "Add")) { session.addProfile(name); name = "" }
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
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BackButton(onBack)
        Text(tx("加密备份", "Encrypted backup"), style = MaterialTheme.typography.headlineSmall)
        SupportText(tx(
            "用你的密码做 Argon2id，再用 AES-GCM 加密。文件由系统文件选择器保存，应用不上传。备份含节点密钥，不含面板令牌和流量历史。规则集文件要重新下载。",
            "Argon2id derives the key and AES-GCM encrypts the file. The system file picker stores it. The app does not upload it. Node secrets are included. Panel tokens and traffic history are not.",
        ))
        InputField(
            password,
            { password = it },
            label = tx("密码，至少 8 位", "Password, at least 8 characters"),
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        )
        PrimaryButton(tx("导出", "Export")) {
            val chars = password.toCharArray()
            pending = session.exportBackup(chars)
            export.launch("hangxian-backup.hxb")
        }
        TonalButton(tx("导入", "Import")) { import.launch(arrayOf("application/octet-stream", "*/*")) }
    }
}

@Composable
fun NodeEditor(session: SessionController, existing: String?, modifier: Modifier, onBack: () -> Unit) {
    val initial = remember(existing) { existing?.let(session::draft) ?: NodeDraft() }
    var draft by remember(existing) { mutableStateOf(initial) }
    var error by remember { mutableStateOf<String?>(null) }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BackButton(onBack)
        Text(tx("编辑节点", "Edit node"), style = MaterialTheme.typography.headlineSmall)
        if (existing != null) {
            val ui by session.state.collectAsStateWithLifecycle()
            SupportText(tx("只在你点按钮时查询出口，不会自动发出请求。", "The exit is queried only when you tap. Nothing is sent automatically."))
            TonalButton(
                if (ui.exitLooking) tx("查询中", "Looking up") else tx("查询出口", "Look up exit"),
                enabled = !ui.exitLooking,
            ) { session.lookupExit() }
            ui.exitLookup?.let { Text(phrase(it), style = MaterialTheme.typography.bodyMedium) }
        }
        ChoiceFlow(
            listOf(Protocols.VLESS, Protocols.TROJAN, Protocols.HYSTERIA2, Protocols.TUIC, Protocols.SHADOWSOCKS, Protocols.WIREGUARD).map { it to it },
            draft.protocol,
        ) { draft = draft.copy(protocol = it) }
        field(draft.name, tx("名称", "Name")) { draft = draft.copy(name = it) }
        field(draft.server, tx("服务器", "Server")) { draft = draft.copy(server = it) }
        field(draft.port, tx("端口", "Port")) { draft = draft.copy(port = it) }
        field(draft.secret, if (draft.protocol == Protocols.WIREGUARD) tx("私钥", "Private key") else "UUID / ${tx("密码", "password")}") {
            draft = draft.copy(secret = it)
        }
        if (draft.protocol == Protocols.TUIC) field(draft.password, tx("密码", "Password")) { draft = draft.copy(password = it) }
        if (draft.protocol == Protocols.SHADOWSOCKS) field(draft.method, tx("加密", "Method")) { draft = draft.copy(method = it) }
        if (draft.protocol == Protocols.VLESS) {
            SoftChip("Reality", draft.reality) { draft = draft.copy(reality = !draft.reality) }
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
        PrimaryButton(tx("保存", "Save")) {
            val problems = ManualNode.problems(draft)
            if (problems.isNotEmpty()) error = problems.first()
            else {
                session.saveManual(draft, existing)
                onBack()
            }
        }
    }
}

@Composable
private fun field(value: String, label: String, onChange: (String) -> Unit) {
    InputField(value, onChange, label = label, singleLine = true)
}

@Composable
fun QrShare(session: SessionController, nodeId: String, modifier: Modifier, onBack: () -> Unit) {
    val state by session.state.collectAsStateWithLifecycle()
    val node = state.nodes.firstOrNull { it.id == nodeId }
    var hideName by remember { mutableStateOf(false) }
    var confirmed by remember { mutableStateOf(false) }
    val blocked = session.shareBlockReason(nodeId)
    val link = if (confirmed && blocked == null) session.shareLink(nodeId, hideName) else null
    val context = LocalContext.current
    // 二维码页始终禁止截屏。离开后再按设置决定是否恢复。
    ProtectWindow(true)
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BackButton(onBack)
        Text(tx("分享节点", "Share node"), style = MaterialTheme.typography.headlineSmall)
        if (blocked != null) {
            SupportText(phrase(blocked))
        } else if (!confirmed) {
            SupportText(tx("确认之前不会画出二维码。", "The QR is not drawn until you confirm."))
        } else if (link == null) {
            SupportText(tx("这个协议没有分享链接。", "This protocol has no share link."))
        } else {
            Text(
                if (hideName) ShareLinkEncoder.HIDDEN_NAME else (node?.name ?: ShareLinkEncoder.HIDDEN_NAME),
                style = MaterialTheme.typography.titleMedium,
            )
            node?.protocol?.let { protocol ->
                Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.primaryContainer) {
                    Text(protocol, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium)
                }
            }
            val grid = remember(link) { QrCodec.encode(link) }
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = Color.White,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Canvas(Modifier.padding(16.dp).size(220.dp)) {
                    val cell = size.minDimension / grid.size
                    for (y in 0 until grid.size) {
                        for (x in 0 until grid.size) {
                            if (!grid.dark[y * grid.size + x]) continue
                            drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell, cell))
                        }
                    }
                }
            }
            SupportText(tx("二维码里有服务器地址和密钥。不要截图发到聊天软件。", "The QR contains the server address and secret. Do not post a screenshot."))
            PrimaryButton(tx("复制链接", "Copy link")) {
                val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("node", link))
            }
        }
    }
    if (!confirmed && blocked == null) {
        AlertDialog(
            onDismissRequest = onBack,
            title = { Text(tx("二维码里有密钥", "The QR contains the secret")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tx(
                        "二维码包含服务器地址和凭据（UUID 或密码）。任何扫到它的人都能直接使用这个节点。分享付费机场节点可能触发设备数限制而被封禁。",
                        "The QR contains the server address and credentials (UUID or password). Anyone who scans it can use the node. Sharing a paid airport node may trigger a device-limit ban.",
                    ))
                    SoftChip(
                        if (hideName) tx("已隐藏节点名", "Name hidden") else tx("隐藏节点名", "Hide node name"),
                        hideName,
                    ) { hideName = !hideName }
                }
            },
            confirmButton = {
                Button(onClick = { confirmed = true }) { Text(tx("确认并显示", "Confirm and show")) }
            },
            dismissButton = {
                TextButton(onClick = onBack) { Text(tx("取消", "Cancel")) }
            },
        )
    }
}

@Composable
fun QrScan(onText: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        BackButton(onBack)
        Text(tx("扫描二维码", "Scan QR"), style = MaterialTheme.typography.headlineSmall)
        SupportText(tx("解码在本机完成，图像不会上传。", "Decoding stays on this device. The image is not uploaded."))
        if (!granted) {
            PrimaryButton(tx("允许相机", "Allow camera")) { request.launch(Manifest.permission.CAMERA) }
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
    HistorySection(days, state.nodes, modifier)
}
