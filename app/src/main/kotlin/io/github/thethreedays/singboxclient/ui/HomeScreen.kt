package io.github.thethreedays.singboxclient.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.thethreedays.singboxclient.core.EngineStatus
import io.github.thethreedays.singboxclient.session.AUTO_NODE_ID
import io.github.thethreedays.singboxclient.session.SessionUiState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun HomeScreen(
    state: SessionUiState,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onSelect: (String) -> Unit = {},
    onGlobalMode: (Boolean) -> Unit = {},
    onTunEnabled: (Boolean) -> Unit = {},
    onShare: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val connected = state.status == EngineStatus.Started || state.status == EngineStatus.Starting
    val selected = state.nodes.firstOrNull { it.selected }
    val activeGroup = state.groups.firstOrNull { it.id == state.activeGroupId }
    val current = when {
        activeGroup != null -> activeGroup.name
        state.autoSelect -> tx("自动选择", "Auto") + (state.recommendedName?.let { " · $it" } ?: "")
        else -> selected?.name ?: tx("未选择节点", "No node")
    }
    val region = when {
        state.autoSelect -> state.nodes.firstOrNull { it.name == state.recommendedName }?.region
        else -> selected?.region
    }.orEmpty()
    val share = HomeShare.target(state)
    val context = LocalContext.current
    val action = if (connected) tx("断开", "Disconnect") else tx("连接", "Connect")
    val caption = state.statusDetail ?: if (connected) {
        current
    } else {
        tx("流量还在本机", "Traffic stays on this device")
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(phrase("航道"), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                StatusPill(statusLabel(state), connected)
            }
            Spacer(Modifier.height(20.dp))
            StatusMark(connected = connected, action = action) {
                if (connected) onDisconnect() else onConnect()
            }
            Spacer(Modifier.height(16.dp))
            Text(statusLabel(state), style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(4.dp))
            Text(
                caption,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
            SegmentedChoices(
                options = listOf("rule" to tx("规则模式", "Rule"), "global" to tx("全局模式", "Global")),
                selected = if (state.globalMode) "global" else "rule",
                onSelect = { onGlobalMode(it == "global") },
            )
            Spacer(Modifier.height(8.dp))
            SegmentedChoices(
                options = listOf("tun" to tx("TUN 全隧道", "TUN tunnel"), "local" to tx("本地代理", "Local proxy")),
                selected = if (state.tunEnabled) "tun" else "local",
                onSelect = { onTunEnabled(it == "tun") },
            )
            if (connected && !state.tunEnabled) {
                Spacer(Modifier.height(12.dp))
                Notice(
                    tx(
                        "仅本地代理模式 · 部分应用和 DNS 不会自动走代理",
                        "Local proxy only · some apps and DNS will not use the proxy automatically",
                    ),
                    quiet = true,
                )
                Spacer(Modifier.height(8.dp))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            state.proxyEndpoint.ifBlank { "127.0.0.1:7890" },
                            modifier = Modifier.weight(1f),
                            style = HangxianMonoMedium,
                        )
                        TextButton(onClick = {
                            val endpoint = state.proxyEndpoint.ifBlank { "127.0.0.1:7890" }
                            val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                            clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("proxy", endpoint))
                        }) { Text(tx("复制", "Copy")) }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            GroupCard {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RegionBadge(region.ifBlank { "·" })
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            tx("当前节点", "Current node"),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(current, style = MaterialTheme.typography.titleMedium)
                    }
                    TextButton(
                        onClick = { share.nodeId?.let(onShare) },
                        enabled = share.nodeId != null,
                    ) { Text(tx("分享", "Share")) }
                }
                val shareNote = share.blocked ?: share.caption
                if (shareNote != null) {
                    Text(
                        phrase(shareNote),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(tx("自动选择", "Auto select"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    HangxianSwitch(
                        checked = state.autoSelect,
                        onCheckedChange = { enabled ->
                            if (enabled) {
                                onSelect(AUTO_NODE_ID)
                            } else {
                                val fallback = state.nodes.firstOrNull { it.name == state.recommendedName }?.id
                                    ?: selected?.id
                                    ?: state.nodes.firstOrNull()?.id
                                if (fallback != null) onSelect(fallback)
                            }
                        },
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            PrimaryButton(action, onClick = { if (connected) onDisconnect() else onConnect() })
            if (!state.libboxLinked) {
                Spacer(Modifier.height(12.dp))
                Notice(
                    tx(
                        "核心还没有链入。界面和解析可以先用，连接要等 libbox 构建完成。",
                        "The core is not linked yet. The screens and parsers work now. Connecting waits until libbox is built.",
                    ),
                    icon = HangxianIcons.Info,
                    quiet = true,
                )
            }
        }
    }
}

@Composable
private fun RegionBadge(code: String) {
    Surface(
        shape = MaterialTheme.shapes.extraSmall,
        color = MaterialTheme.colorScheme.primaryContainer,
    ) {
        Text(
            code.take(2).uppercase(),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            style = HangxianMonoMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}

/**
 * 首页航海仪表盘主控按钮：静止、清晰，无呼吸光晕；
 * 仅在连接状态变化时做 240ms 的色彩过渡。
 */
@Composable
private fun StatusMark(connected: Boolean, action: String, onClick: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    val hairline = MaterialTheme.colorScheme.outlineVariant
    val tickColor by animateColorAsState(
        if (connected) accent.copy(alpha = 0.65f) else hairline,
        tween(240),
        label = "tick",
    )
    val guideColor by animateColorAsState(
        if (connected) accent else hairline,
        tween(240),
        label = "guide",
    )
    val fill by animateColorAsState(
        if (connected) accent else MaterialTheme.colorScheme.surfaceContainerLowest,
        tween(240),
        label = "fill",
    )
    val content by animateColorAsState(
        if (connected) MaterialTheme.colorScheme.onPrimary else accent,
        tween(240),
        label = "content",
    )
    val borderColor by animateColorAsState(
        if (connected) accent else MaterialTheme.colorScheme.outline,
        tween(240),
        label = "border",
    )
    Box(Modifier.size(188.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(188.dp)) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val outerR = size.minDimension / 2f - 2.dp.toPx()
            val innerR = outerR * 0.72f
            drawCircle(
                color = hairline,
                radius = outerR,
                center = center,
                style = Stroke(width = 1.dp.toPx()),
            )
            val ticks = 24
            for (i in 0 until ticks) {
                val angle = (i * (360.0 / ticks) - 90.0) * PI / 180.0
                val major = i % 6 == 0
                val len = if (major) 10.dp.toPx() else 5.dp.toPx()
                val startR = outerR - 6.dp.toPx()
                val endR = startR - len
                val start = Offset(
                    center.x + (cos(angle) * startR).toFloat(),
                    center.y + (sin(angle) * startR).toFloat(),
                )
                val end = Offset(
                    center.x + (cos(angle) * endR).toFloat(),
                    center.y + (sin(angle) * endR).toFloat(),
                )
                drawLine(
                    color = if (major && connected) accent else tickColor,
                    start = start,
                    end = end,
                    strokeWidth = if (major) 2.dp.toPx() else 1.2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
            drawCircle(
                color = guideColor,
                radius = innerR,
                center = center,
                style = Stroke(width = if (connected) 1.5.dp.toPx() else 1.dp.toPx()),
            )
        }
        Surface(
            modifier = Modifier
                .size(96.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = action },
            shape = CircleShape,
            color = fill,
            shadowElevation = 0.dp,
            tonalElevation = 0.dp,
            border = BorderStroke(1.5.dp, borderColor),
        ) {
            Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
            ) {
                Icon(HangxianIcons.Power, contentDescription = null, tint = content, modifier = Modifier.size(24.dp))
                Text(action, style = MaterialTheme.typography.labelLarge, color = content)
            }
        }
    }
}

@Composable
private fun statusLabel(state: SessionUiState): String = when (state.status) {
    EngineStatus.Stopped -> phrase("未连接")
    EngineStatus.Starting -> phrase("正在连接")
    EngineStatus.Started -> phrase("已连接")
    EngineStatus.Stopping -> phrase("正在断开")
}
